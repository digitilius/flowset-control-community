/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.cmmn.impl;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableCmmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableCaseDefinition;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableCmmnClientFactoryTest {

    private static final String BASIC_AUTH = "Basic YWRtaW46dGVzdA==";

    private final FlowableCmmnApiClient cmmnClient = mock(FlowableCmmnApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final AtomicReference<FeignClientCreationContext<?>> capturedContext = new AtomicReference<>();

    private BpmEngine engine;
    private FlowableCmmnClientFactory factory;

    @BeforeEach
    void setUp() {
        engine = mock(BpmEngine.class);
        when(engine.getBaseUrl()).thenReturn("http://localhost:8080/process-api");
        when(authenticator.createLockAwareAuthInterceptor(engine)).thenReturn(template ->
                template.header(HttpHeaders.AUTHORIZATION, BASIC_AUTH));
        when(feignClientProvider.createClient(any())).thenAnswer(invocation -> {
            capturedContext.set(invocation.getArgument(0));
            return cmmnClient;
        });
        factory = new FlowableCmmnClientFactory(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder());
    }

    @Test
    @DisplayName("CMMN client URL is derived from process-api base URL")
    void givenEngine_whenCreateClient_thenCmmnApiUrlAndInterceptors() {
        factory.createClient(engine);

        assertThat(capturedContext.get().getClientClass()).isEqualTo(FlowableCmmnApiClient.class);
        assertThat(capturedContext.get().getUrl()).isEqualTo("http://localhost:8080/cmmn-api");
        assertThat(capturedContext.get().getErrorDecoder()).isInstanceOf(FlowableFeignErrorDecoder.class);

        RequestInterceptor interceptor = capturedContext.get().getRequestInterceptor();
        assertThat(interceptor).isNotNull();

        RequestTemplate listRequest = templateForPath("/cmmn-repository/case-definitions");
        interceptor.apply(listRequest);
        assertThat(headerValues(listRequest, HttpHeaders.AUTHORIZATION)).containsExactly(BASIC_AUTH);
        assertThat(headerValues(listRequest, HttpHeaders.ACCEPT)).isEmpty();

        RequestTemplate resourceRequest = templateForPath("/cmmn-repository/case-definitions/oneTask:1:4/resourcedata");
        interceptor.apply(resourceRequest);
        assertThat(headerValues(resourceRequest, HttpHeaders.AUTHORIZATION)).containsExactly(BASIC_AUTH);
        assertThat(headerValues(resourceRequest, HttpHeaders.ACCEPT)).containsExactly(MediaType.ALL_VALUE);

        RequestTemplate diagramRequest = templateForPath("/cmmn-runtime/case-instances/42/diagram");
        interceptor.apply(diagramRequest);
        assertThat(headerValues(diagramRequest, HttpHeaders.ACCEPT)).containsExactly(MediaType.ALL_VALUE);
    }

    @Test
    @DisplayName("CMMN API availability follows case-definitions probe")
    void givenCaseDefinitions_whenIsCmmnApiAvailable_thenTrueOnSuccess() {
        FlowableDataResponse<FlowableCaseDefinition> body = new FlowableDataResponse<>();
        when(cmmnClient.listCaseDefinitions(
                null, null, null, null, null, null, null, null, null, null, null,
                0, 1, null, null)).thenReturn(ResponseEntity.ok(body));

        assertThat(factory.isCmmnApiAvailable(engine)).isTrue();
    }

    @Test
    @DisplayName("Missing CMMN API is treated as unavailable on empty response")
    void givenEmptyProbe_whenIsCmmnApiAvailable_thenFalse() {
        when(cmmnClient.listCaseDefinitions(
                null, null, null, null, null, null, null, null, null, null, null,
                0, 1, null, null)).thenReturn(ResponseEntity.status(HttpStatus.OK).build());

        assertThat(factory.isCmmnApiAvailable(engine)).isFalse();
    }

    private static RequestTemplate templateForPath(String path) {
        RequestTemplate template = new RequestTemplate();
        template.uri(path);
        return template;
    }

    private static java.util.Collection<String> headerValues(RequestTemplate template, String name) {
        return template.headers().getOrDefault(name, java.util.List.of());
    }
}