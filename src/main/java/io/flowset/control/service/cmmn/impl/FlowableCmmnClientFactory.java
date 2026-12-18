/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.cmmn.impl;

import feign.FeignException;
import feign.RequestInterceptor;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableCaseDefinition;
import io.flowset.control.restsupport.flowable.FlowableCmmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableCmmnResourceAcceptInterceptor;
import io.flowset.control.restsupport.flowable.FlowableCmmnUrls;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableFeignErrors;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * Creates Feign clients for the Flowable CMMN REST API at the URL derived from the engine process base URL.
 */
@Component("control_FlowableCmmnClientFactory")
@Slf4j
public class FlowableCmmnClientFactory {

    protected final EngineService engineService;
    protected final FeignClientProvider feignClientProvider;
    protected final EngineAuthenticator engineAuthenticator;
    protected final FlowableFeignErrorDecoder errorDecoder;

    public FlowableCmmnClientFactory(EngineService engineService,
                                     FeignClientProvider feignClientProvider,
                                     EngineAuthenticator engineAuthenticator,
                                     FlowableFeignErrorDecoder errorDecoder) {
        this.engineService = engineService;
        this.feignClientProvider = feignClientProvider;
        this.engineAuthenticator = engineAuthenticator;
        this.errorDecoder = errorDecoder;
    }

    public FlowableCmmnApiClient createClient() {
        BpmEngine engine = engineService.getSelectedEngine();
        if (engine == null) {
            throw new EngineNotSelectedException("BPM engine not selected");
        }
        return createClient(engine);
    }

    public FlowableCmmnApiClient createClient(BpmEngine engine) {
        String cmmnUrl = cmmnBaseUrl(engine);
        RequestInterceptor authInterceptor = engineAuthenticator.createLockAwareAuthInterceptor(engine);
        RequestInterceptor cmmnInterceptors = template -> {
            authInterceptor.apply(template);
            new FlowableCmmnResourceAcceptInterceptor().apply(template);
        };
        FeignClientCreationContext<FlowableCmmnApiClient> context =
                new FeignClientCreationContext<>(FlowableCmmnApiClient.class)
                        .setUrl(cmmnUrl)
                        .setErrorDecoder(errorDecoder)
                        .setRequestInterceptor(cmmnInterceptors);
        return feignClientProvider.createClient(context);
    }

    public String cmmnBaseUrl(BpmEngine engine) {
        String cmmnUrl = FlowableCmmnUrls.cmmnBaseUrl(engine.getBaseUrl());
        if (StringUtils.isBlank(cmmnUrl)) {
            throw new IllegalStateException("Cannot derive CMMN API URL from engine base URL '"
                    + engine.getBaseUrl() + "'");
        }
        return cmmnUrl;
    }

    /**
     * Probes {@code GET /cmmn-repository/case-definitions?size=1}. Returns {@code false} on 403/404 so APP-role
     * credentials still work (unlike {@code cmmn-management/engine}).
     */
    public boolean isCmmnApiAvailable(BpmEngine engine) {
        try {
            ResponseEntity<FlowableDataResponse<FlowableCaseDefinition>> response =
                    createClient(engine).listCaseDefinitions(
                            null, null, null, null, null, null, null, null, null, null, null,
                            0, 1, null, null);
            return response.getStatusCode().is2xxSuccessful() && response.getBody() != null;
        } catch (FeignException e) {
            if (e.status() == 403 || e.status() == 404) {
                log.debug("CMMN API not available at {} for engine {}: HTTP {}",
                        cmmnBaseUrl(engine), engine.getId(), e.status());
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
}