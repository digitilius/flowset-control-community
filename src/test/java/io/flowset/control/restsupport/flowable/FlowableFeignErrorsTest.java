/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import feign.Request;
import feign.RequestTemplate;
import feign.Response;
import feign.FeignException;
import io.flowset.control.exception.RemoteProcessEngineException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FlowableFeignErrorsTest {

    private final FlowableFeignErrorDecoder decoder = new FlowableFeignErrorDecoder();

    @Test
    @DisplayName("Decoded Flowable 404 is treated as not found")
    void givenDecodedNotFound_whenIsNotFound_thenTrue() {
        Exception decoded = decode(404, "{\"message\":\"Not found\",\"exception\":\"Could not find a job with id 'x'.\"}");

        assertThat(FlowableFeignErrors.isNotFound(decoded)).isTrue();
    }

    @Test
    @DisplayName("Raw Feign 404 is treated as not found")
    void givenFeignNotFound_whenIsNotFound_thenTrue() {
        assertThat(FlowableFeignErrors.isNotFound(feignNotFound())).isTrue();
    }

    @Test
    @DisplayName("Decoded Flowable 409 is treated as conflict")
    void givenDecodedConflict_whenIsConflict_thenTrue() {
        Exception decoded = decode(409, "{\"message\":\"Conflict\",\"exception\":\"Already exists\"}");

        assertThat(FlowableFeignErrors.isConflict(decoded)).isTrue();
    }

    @Test
    @DisplayName("Flowable 500 duplicate variable body triggers conflict for PUT fallback")
    void givenDuplicateVariable500_whenIsConflict_thenTrue() {
        Exception decoded = decode(500,
                "{\"message\":\"Internal server error\",\"exception\":\"Variable 'binVar' is already present on execution 'exec-1'.\"}");

        assertThat(FlowableFeignErrors.isConflict(decoded)).isTrue();
    }

    @Test
    @DisplayName("Decoded 404 retains transport cause for status inspection")
    void givenDecodedNotFound_whenCause_thenFeignException404() {
        Exception decoded = decode(404, "{\"message\":\"Not found\",\"exception\":\"missing\"}");

        assertThat(decoded).isInstanceOf(RemoteProcessEngineException.class);
        RemoteProcessEngineException remote = (RemoteProcessEngineException) decoded;
        assertThat(remote.getHttpStatus()).isEqualTo(404);
        assertThat(remote.getCause()).isInstanceOf(FeignException.class);
        assertThat(((FeignException) remote.getCause()).status()).isEqualTo(404);
    }

    private Exception decode(int status, String body) {
        Request request = Request.create(Request.HttpMethod.GET, "http://localhost/process-api/management/jobs/x",
                Map.of(), null, StandardCharsets.UTF_8, new RequestTemplate());
        Response response = Response.builder()
                .status(status)
                .reason("error")
                .request(request)
                .body(body, StandardCharsets.UTF_8)
                .build();
        return decoder.decode("FlowableManagementApiClient#getExecutableJob(String)", response);
    }

    private static RuntimeException feignNotFound() {
        Request request = Request.create(Request.HttpMethod.GET, "/x", Map.of(), null, new RequestTemplate());
        Response response = Response.builder()
                .status(404)
                .reason("Not Found")
                .request(request)
                .body("{}", StandardCharsets.UTF_8)
                .build();
        return FeignException.errorStatus("get", response);
    }
}