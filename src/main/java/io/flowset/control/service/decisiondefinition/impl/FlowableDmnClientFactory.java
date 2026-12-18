/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.decisiondefinition.impl;

import feign.FeignException;
import feign.RequestInterceptor;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableDmnResourceAcceptInterceptor;
import io.flowset.control.restsupport.flowable.FlowableDmnUrls;
import io.flowset.control.restsupport.flowable.FlowableEngineInfo;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableFeignErrors;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * Creates Feign clients for the Flowable DMN REST API at the URL derived from the engine process base URL.
 */
@Component("control_FlowableDmnClientFactory")
@Slf4j
public class FlowableDmnClientFactory {

    protected final EngineService engineService;
    protected final FeignClientProvider feignClientProvider;
    protected final EngineAuthenticator engineAuthenticator;
    protected final FlowableFeignErrorDecoder errorDecoder;

    public FlowableDmnClientFactory(EngineService engineService,
                                    FeignClientProvider feignClientProvider,
                                    EngineAuthenticator engineAuthenticator,
                                    FlowableFeignErrorDecoder errorDecoder) {
        this.engineService = engineService;
        this.feignClientProvider = feignClientProvider;
        this.engineAuthenticator = engineAuthenticator;
        this.errorDecoder = errorDecoder;
    }

    /**
     * Client for the currently selected Flowable engine.
     */
    public FlowableDmnApiClient createClient() {
        BpmEngine engine = engineService.getSelectedEngine();
        if (engine == null) {
            throw new EngineNotSelectedException("BPM engine not selected");
        }
        return createClient(engine);
    }

    /**
     * Client for a specific engine connection.
     */
    public FlowableDmnApiClient createClient(BpmEngine engine) {
        String dmnUrl = dmnBaseUrl(engine);
        RequestInterceptor authInterceptor = engineAuthenticator.createLockAwareAuthInterceptor(engine);
        RequestInterceptor dmnInterceptors = template -> {
            authInterceptor.apply(template);
            new FlowableDmnResourceAcceptInterceptor().apply(template);
        };
        FeignClientCreationContext<FlowableDmnApiClient> context =
                new FeignClientCreationContext<>(FlowableDmnApiClient.class)
                        .setUrl(dmnUrl)
                        .setErrorDecoder(errorDecoder)
                        .setRequestInterceptor(dmnInterceptors);
        return feignClientProvider.createClient(context);
    }

    /**
     * DMN API base URL derived from the engine's process REST URL.
     */
    public String dmnBaseUrl(BpmEngine engine) {
        String dmnUrl = FlowableDmnUrls.dmnBaseUrl(engine.getBaseUrl());
        if (StringUtils.isBlank(dmnUrl)) {
            throw new IllegalStateException("Cannot derive DMN API URL from engine base URL '"
                    + engine.getBaseUrl() + "'");
        }
        return dmnUrl;
    }

    /**
     * Probes {@code GET /dmn-management/engine}. Returns {@code false} when the DMN API responds with 403 or 404.
     */
    public boolean isDmnApiAvailable(BpmEngine engine) {
        try {
            ResponseEntity<FlowableEngineInfo> response = createClient(engine).getDmnEngineInfo();
            return response.getStatusCode().is2xxSuccessful() && response.getBody() != null;
        } catch (FeignException e) {
            if (e.status() == 403 || e.status() == 404) {
                log.debug("DMN API not available at {} for engine {}: HTTP {}",
                        dmnBaseUrl(engine), engine.getId(), e.status());
                return false;
            }
            throw e;
        } catch (RuntimeException e) {
            if (FlowableFeignErrors.isNotFound(e)) {
                return false;
            }
            throw e;
        }
    }

    /**
     * DMN engine version from {@code /dmn-management/engine}, or {@code null} when unavailable.
     */
    @Nullable
    public String getDmnEngineVersion(BpmEngine engine) {
        if (!isDmnApiAvailable(engine)) {
            return null;
        }
        ResponseEntity<FlowableEngineInfo> response = createClient(engine).getDmnEngineInfo();
        FlowableEngineInfo body = response.getBody();
        return body != null ? body.getVersion() : null;
    }
}