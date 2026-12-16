/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.engine.impl;

import feign.FeignException;
import feign.RequestInterceptor;
import io.flowset.control.entity.EngineConnectionCheckResult;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.property.EngineConnectionCheckProperties;
import io.flowset.control.property.EngineProperties;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableEngineInfo;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.service.engine.ZoneOffsetSource;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableEngineConnectionProviderTest {

    private final UUID engineId = UUID.randomUUID();
    private final FlowableProcessApiClient api = mock(FlowableProcessApiClient.class);
    private final AtomicReference<FeignClientCreationContext<?>> captured = new AtomicReference<>();
    private final RequestInterceptor lockAware = template -> {
    };
    private final RequestInterceptor stateless = template -> {
    };

    private BpmEngine engine;
    private FlowableEngineConnectionProvider provider;

    @BeforeEach
    void setUp() {
        engine = mock(BpmEngine.class);
        when(engine.getId()).thenReturn(engineId);
        when(engine.getBaseUrl()).thenReturn("http://localhost:8080/process-api");

        FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
        when(feignClientProvider.createClient(any())).thenAnswer(invocation -> {
            captured.set(invocation.getArgument(0));
            return api;
        });

        EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
        when(authenticator.createLockAwareAuthInterceptor(engine)).thenReturn(lockAware);
        when(authenticator.createStatelessAuthInterceptor(engine)).thenReturn(stateless);

        EngineTimeResolver engineTimeResolver = new EngineTimeResolver(mock(io.flowset.control.service.engine.EngineService.class),
                new EngineProperties(null, "Flowable", null, 10_000L, 3_600_000L));
        provider = new FlowableEngineConnectionProvider(feignClientProvider,
                new EngineConnectionCheckProperties(30, 1000, 1000, 1, 100),
                authenticator, engineTimeResolver, new FlowableFeignErrorDecoder());
    }

    @Test
    @DisplayName("Successful management engine response sets the version")
    void givenEngineInfo_whenCheck_thenVersionStored() {
        FlowableEngineInfo info = new FlowableEngineInfo();
        info.setVersion("8.0.0");
        when(api.getEngineInfo()).thenReturn(ResponseEntity.ok(info));
        EngineConnectionCheckResult result = new EngineConnectionCheckResult();

        provider.check(engine, result);

        assertThat(result.getSuccess()).isTrue();
        assertThat(result.getVersion()).isEqualTo("8.0.0");
        assertThat(captured.get().getClientClass()).isEqualTo(FlowableProcessApiClient.class);
        assertThat(captured.get().getUrl()).isEqualTo("http://localhost:8080/process-api");
        assertThat(captured.get().getErrorDecoder()).isInstanceOf(FlowableFeignErrorDecoder.class);
        assertThat(captured.get().getRequestInterceptor()).isSameAs(lockAware);
    }

    @Test
    @DisplayName("A rejected call marks the check as failed")
    void givenUnauthorized_whenCheck_thenCheckFails() {
        when(api.getEngineInfo()).thenThrow(mock(FeignException.class));
        EngineConnectionCheckResult result = new EngineConnectionCheckResult();

        provider.check(engine, result);

        assertThat(result.getSuccess()).isFalse();
    }

    @Test
    @DisplayName("Version loading uses stateless authentication")
    void givenEngineInfo_whenGetVersion_thenVersionReturned() {
        FlowableEngineInfo info = new FlowableEngineInfo();
        info.setName("default");
        info.setVersion("8.0.0");
        when(api.getEngineInfo()).thenReturn(ResponseEntity.ok(info));

        assertThat(provider.getVersion(engine)).isEqualTo("8.0.0");
        assertThat(captured.get().getRequestInterceptor()).isSameAs(stateless);
    }

    @Test
    @DisplayName("A failed version loading throws a connection exception")
    void givenUnauthorized_whenGetVersion_thenConnectionFailed() {
        FeignException failure = mock(FeignException.class);
        when(failure.status()).thenReturn(401);
        when(failure.getMessage()).thenReturn("Unauthorized");
        when(api.getEngineInfo()).thenThrow(failure);

        assertThatThrownBy(() -> provider.getVersion(engine))
                .isInstanceOf(EngineConnectionFailedException.class);
    }

    @Test
    @DisplayName("Zone offset is taken from the latest deployment and accepts both offset spellings")
    void givenDeploymentQuery_whenGetZoneOffsetSources_thenBothOffsetSpellingsParse() {
        ZoneOffsetSource source = provider.getZoneOffsetSources(engine).get(0);

        assertThat(source.getPath()).isEqualTo(
                "/repository/deployments?start=0&size=1&sort=deploymentTime&order=desc");
        assertThat(source.getDateField()).isEqualTo("deploymentTime");
        assertThat(source.getDateFormatter()).isSameAs(FlowableDateFormats.OFFSET_DATE_TIME);
        assertThat(OffsetDateTime.parse("2010-10-13T14:54:26.750+02:00", source.getDateFormatter()).getOffset())
                .isEqualTo(ZoneOffset.ofHours(2));
        assertThat(OffsetDateTime.parse("2010-10-13T14:54:26.750+0000", source.getDateFormatter()).getOffset())
                .isEqualTo(ZoneOffset.UTC);
    }
}
