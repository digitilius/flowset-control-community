/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.engine.impl;

import feign.FeignException;
import io.flowset.control.entity.EngineConnectionCheckResult;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.property.EngineConnectionCheckProperties;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableEngineInfo;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableQueries;
import io.flowset.control.service.engine.EngineConnectionProvider;
import io.flowset.control.service.engine.ZoneOffsetSource;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.jmix.core.Id;
import io.jmix.core.Sort;
import io.jmix.core.event.EntityChangedEvent;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Connects to a Flowable BPMN engine through its Process API.
 * <p>
 * The base URL stored on the engine is the process REST root, for example {@code http://localhost:8080/process-api}
 * for digitilius/flowable-engine (Flowable 8, history level {@code audit}). Authentication is the engine's existing
 * HTTP Basic (or header / OAuth) configuration. {@code GET /management/engine} reports the version; on
 * digitilius/flowable-engine that path is limited to the administrator account, so the connection must use it.
 * The server offset is read from the latest deployment time, which Flowable may write as {@code +02:00} or
 * {@code +0000}. An engine with no deployments has no offset.
 */
@Component("control_FlowableEngineConnectionProvider")
@Slf4j
public class FlowableEngineConnectionProvider implements EngineConnectionProvider {

    protected static final String DEPLOYMENT_TIME = "deploymentTime";

    protected final FeignClientProvider feignClientProvider;
    protected final EngineConnectionCheckProperties checkProperties;
    protected final EngineAuthenticator engineAuthenticator;
    protected final EngineTimeResolver engineTimeResolver;
    protected final FlowableFeignErrorDecoder errorDecoder;

    protected final Map<UUID, FlowableProcessApiClient> clientByEngineId = new ConcurrentHashMap<>();

    public FlowableEngineConnectionProvider(FeignClientProvider feignClientProvider,
                                            EngineConnectionCheckProperties checkProperties,
                                            EngineAuthenticator engineAuthenticator,
                                            EngineTimeResolver engineTimeResolver,
                                            FlowableFeignErrorDecoder errorDecoder) {
        this.feignClientProvider = feignClientProvider;
        this.checkProperties = checkProperties;
        this.engineAuthenticator = engineAuthenticator;
        this.engineTimeResolver = engineTimeResolver;
        this.errorDecoder = errorDecoder;
    }

    @Override
    public void check(BpmEngine engine, EngineConnectionCheckResult result) {
        FlowableProcessApiClient client = clientByEngineId
                .computeIfAbsent(engine.getId(), engineId -> createClient(engine, true));
        try {
            ResponseEntity<FlowableEngineInfo> response = engineTimeResolver.registerEngineTime(
                    engine.getId(), client::getEngineInfo);
            if (response.getStatusCode().is2xxSuccessful()) {
                result.setSuccess(true);
                result.setVersion(versionOf(response.getBody()));
            } else {
                log.error("Error while Flowable engine version loading, status code {}", response.getStatusCode());
                result.setSuccess(false);
            }
        } catch (FeignException | RemoteProcessEngineException e) {
            log.error("Error while Flowable engine version loading: {}", e.getMessage());
            result.setSuccess(false);
        }
    }

    @Override
    public String getVersion(BpmEngine engine) {
        try {
            FlowableProcessApiClient client = createClient(engine, false);
            ResponseEntity<FlowableEngineInfo> response = engineTimeResolver.registerEngineTime(
                    engine.getId(), client::getEngineInfo);
            if (response.getStatusCode().is2xxSuccessful()) {
                return versionOf(response.getBody());
            }
            throw new EngineConnectionFailedException(response.getStatusCode().value(), "Unable to get an engine version");
        } catch (FeignException e) {
            log.error("Error on loading the version from Flowable engine '{}': {}", engine.getBaseUrl(), e.getMessage());
            throw new EngineConnectionFailedException(e.status(), e.getMessage());
        } catch (RemoteProcessEngineException e) {
            log.error("Error on loading the version from Flowable engine '{}': {}", engine.getBaseUrl(), e.getMessage());
            throw new EngineConnectionFailedException(e.getMessage(), -1, e.getResponseMessage());
        }
    }

    @Override
    public List<ZoneOffsetSource> getZoneOffsetSources(BpmEngine engine) {
        FlowableQueries.FlowableListQuery page = FlowableQueries.list(0, 1,
                Sort.by(Sort.Direction.DESC, DEPLOYMENT_TIME),
                Map.of(DEPLOYMENT_TIME, DEPLOYMENT_TIME));
        return List.of(new ZoneOffsetSource()
                .setPath("/repository/deployments?" + FlowableQueries.toQueryString(page))
                .setDateField(DEPLOYMENT_TIME)
                .setDateFormatter(FlowableDateFormats.OFFSET_DATE_TIME));
    }

    protected FlowableProcessApiClient createClient(BpmEngine engine, boolean lockAware) {
        FeignClientCreationContext<FlowableProcessApiClient> context =
                new FeignClientCreationContext<>(FlowableProcessApiClient.class)
                        .setUrl(engine.getBaseUrl())
                        .setErrorDecoder(errorDecoder)
                        .setRequestInterceptor(lockAware
                                ? engineAuthenticator.createLockAwareAuthInterceptor(engine)
                                : engineAuthenticator.createStatelessAuthInterceptor(engine));
        if (lockAware) {
            context.setMaxRetries(checkProperties.getMaxRetries())
                    .setRetryTimeout(checkProperties.getRetryTimeout())
                    .setConnectTimeout(checkProperties.getConnectTimeout())
                    .setReadTimeout(checkProperties.getReadTimeout());
        }
        return feignClientProvider.createClient(context);
    }

    protected String versionOf(FlowableEngineInfo info) {
        if (info == null || StringUtils.isBlank(info.getVersion())) {
            log.warn("Empty version is returned while Flowable engine version loading");
            return "";
        }
        return info.getVersion();
    }

    @TransactionalEventListener
    public void onBpmEngineChangedAfterCommit(final EntityChangedEvent<BpmEngine> event) {
        Id<BpmEngine> entityId = event.getEntityId();
        if (event.getType() == EntityChangedEvent.Type.DELETED
                || event.getType() == EntityChangedEvent.Type.UPDATED) {
            clientByEngineId.remove((UUID) entityId.getValue());
        }
    }
}
