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

class FlowableFeignErrorDecoderTest {

    private final FlowableFeignErrorDecoder decoder = new FlowableFeignErrorDecoder();

    @Test
    @DisplayName("Flowable ErrorInfo becomes a remote engine exception")
    void givenErrorInfo_whenDecode_thenRemoteExceptionCarriesMessages() {
        Response response = response(400, "{\"message\":\"Bad request\",\"exception\":\"Unknown process key\"}");

        Exception decoded = decoder.decode("FlowableProcessApiClient#getEngineInfo()", response);

        assertThat(decoded).isInstanceOf(RemoteProcessEngineException.class);
        RemoteProcessEngineException engineException = (RemoteProcessEngineException) decoded;
        assertThat(engineException.getResponseMessage()).isEqualTo("Unknown process key");
        assertThat(engineException.getEngineExceptionType()).isEqualTo("Bad request");
    }

    @Test
    @DisplayName("A body that is not ErrorInfo is left to the default decoder")
    void givenPlainText_whenDecode_thenFeignExceptionReturned() {
        Response response = response(401, "Unauthorized");

        Exception decoded = decoder.decode("FlowableProcessApiClient#getEngineInfo()", response);

        assertThat(decoded).isInstanceOf(FeignException.class);
        assertThat(((FeignException) decoded).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("An empty body is left to the default decoder")
    void givenEmptyBody_whenDecode_thenFeignExceptionReturned() {
        Response response = response(403, "");

        Exception decoded = decoder.decode("FlowableProcessApiClient#getEngineInfo()", response);

        assertThat(decoded).isInstanceOf(FeignException.class);
    }

    @Test
    @DisplayName("Flowable not-found keeps HTTP status and Feign cause")
    void givenNotFoundErrorInfo_whenDecode_thenStatusAndCausePreserved() {
        Response response = response(404, "{\"message\":\"Not found\",\"exception\":\"Could not find a job with id 'j'.\"}");

        Exception decoded = decoder.decode("FlowableManagementApiClient#getExecutableJob(String)", response);

        assertThat(decoded).isInstanceOf(RemoteProcessEngineException.class);
        RemoteProcessEngineException engineException = (RemoteProcessEngineException) decoded;
        assertThat(engineException.getHttpStatus()).isEqualTo(404);
        assertThat(engineException.getCause()).isInstanceOf(FeignException.class);
        assertThat(((FeignException) engineException.getCause()).status()).isEqualTo(404);
    }

    private static Response response(int status, String body) {
        Request request = Request.create(Request.HttpMethod.GET, "http://localhost/process-api/management/engine",
                Map.of(), null, StandardCharsets.UTF_8, new RequestTemplate());
        return Response.builder()
                .status(status)
                .reason("error")
                .request(request)
                .body(body, StandardCharsets.UTF_8)
                .build();
    }
}
