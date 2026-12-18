/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.decisiondefinition.impl;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableEngineInfo;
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

import java.util.Collection;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableDmnClientFactoryTest {

    private static final String BASIC_AUTH = "Basic YWRtaW46dGVzdA==";

    private final FlowableDmnApiClient dmnClient = mock(FlowableDmnApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final AtomicReference<FeignClientCreationContext<?>> capturedContext = new AtomicReference<>();

    private BpmEngine engine;
    private FlowableDmnClientFactory factory;

    @BeforeEach
    void setUp() {
        engine = mock(BpmEngine.class);
        when(engine.getBaseUrl()).thenReturn("http://localhost:8080/process-api");
        when(authenticator.createLockAwareAuthInterceptor(engine)).thenReturn(template ->
                template.header(HttpHeaders.AUTHORIZATION, BASIC_AUTH));
        when(feignClientProvider.createClient(any())).thenAnswer(invocation -> {
            capturedContext.set(invocation.getArgument(0));
            return dmnClient;
        });
        factory = new FlowableDmnClientFactory(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder());
    }

    @Test
    @DisplayName("DMN client URL is derived from process-api base URL")
    void givenEngine_whenCreateClient_thenDmnApiUrlAndFlowableDecoderUsed() {
        factory.createClient(engine);

        assertThat(capturedContext.get().getClientClass()).isEqualTo(FlowableDmnApiClient.class);
        assertThat(capturedContext.get().getUrl()).isEqualTo("http://localhost:8080/dmn-api");
        assertThat(capturedContext.get().getErrorDecoder()).isInstanceOf(FlowableFeignErrorDecoder.class);

        RequestInterceptor interceptor = capturedContext.get().getRequestInterceptor();
        assertThat(interceptor).isNotNull();

        RequestTemplate listRequest = templateForPath("/dmn-repository/decisions");
        interceptor.apply(listRequest);
        assertThat(headerValues(listRequest, HttpHeaders.AUTHORIZATION)).containsExactly(BASIC_AUTH);
        assertThat(headerValues(listRequest, HttpHeaders.ACCEPT)).isEmpty();

        RequestTemplate resourceRequest = templateForPath("/dmn-repository/decisions/credit-check:1:abc/resourcedata");
        interceptor.apply(resourceRequest);
        assertThat(headerValues(resourceRequest, HttpHeaders.AUTHORIZATION)).containsExactly(BASIC_AUTH);
        assertThat(headerValues(resourceRequest, HttpHeaders.ACCEPT))
                .containsExactly(MediaType.APPLICATION_XML_VALUE);
    }

    @Test
    @DisplayName("DMN API availability follows dmn-management/engine response")
    void givenEngineInfo_whenIsDmnApiAvailable_thenTrueOnSuccess() {
        FlowableEngineInfo info = new FlowableEngineInfo();
        info.setVersion("8.0.0");
        when(dmnClient.getDmnEngineInfo()).thenReturn(ResponseEntity.ok(info));

        assertThat(factory.isDmnApiAvailable(engine)).isTrue();
        assertThat(factory.getDmnEngineVersion(engine)).isEqualTo("8.0.0");
    }

    @Test
    @DisplayName("Missing DMN engine info is treated as unavailable")
    void givenEmptyEngineInfo_whenIsDmnApiAvailable_thenFalse() {
        when(dmnClient.getDmnEngineInfo()).thenReturn(ResponseEntity.status(HttpStatus.OK).build());

        assertThat(factory.isDmnApiAvailable(engine)).isFalse();
        assertThat(factory.getDmnEngineVersion(engine)).isNull();
    }

    private static RequestTemplate templateForPath(String path) {
        RequestTemplate template = new RequestTemplate();
        template.uri(path);
        return template;
    }

    private static Collection<String> headerValues(RequestTemplate template, String name) {
        return template.headers().getOrDefault(name, java.util.List.of());
    }
}