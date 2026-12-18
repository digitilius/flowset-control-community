/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import feign.Response;
import feign.codec.ErrorDecoder;
import io.flowset.control.exception.RemoteProcessEngineException;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

/**
 * Reads a Flowable {@code ErrorInfo} body ({@code message}, {@code exception}). A body that is not that shape,
 * including an empty Spring Security challenge, is left to Feign's default decoder. This decoder is not the Camunda
 * decoder: a Camunda {@code type} is not a class name here, and applying the Camunda decoder would misread the body.
 */
public class FlowableFeignErrorDecoder implements ErrorDecoder {

    protected static final Logger log = LoggerFactory.getLogger(FlowableFeignErrorDecoder.class);

    protected final ErrorDecoder defaultErrorDecoder;
    protected final JsonMapper objectMapper;

    public FlowableFeignErrorDecoder() {
        this.objectMapper = new JsonMapper();
        this.defaultErrorDecoder = new Default();
    }

    @Override
    public Exception decode(String methodKey, Response response) {
        if (response.body() == null) {
            return defaultErrorDecoder.decode(methodKey, response);
        }

        byte[] body;
        try {
            body = IOUtils.toByteArray(response.body().asInputStream());
        } catch (IOException e) {
            log.error("Unable to read error response from Flowable: {}", e.getMessage(), e);
            return defaultErrorDecoder.decode(methodKey, response);
        }

        Response buffered = response.toBuilder().body(body).build();
        FlowableErrorResponse error = readError(body);
        if (error == null || (StringUtils.isBlank(error.getMessage()) && StringUtils.isBlank(error.getException()))) {
            return defaultErrorDecoder.decode(methodKey, buffered);
        }

        String detail = StringUtils.isNotBlank(error.getException()) ? error.getException() : error.getMessage();
        if (StringUtils.isBlank(detail)) {
            detail = response.reason();
        }
        String responseMessage = formatResponseMessage(response.status(), detail);
        Exception transport = defaultErrorDecoder.decode(methodKey, buffered);
        int httpStatus = response.status();
        int causeStatus = transport instanceof feign.FeignException feignException
                ? feignException.status()
                : httpStatus;
        return new RemoteProcessEngineException(
                "Error during remote BPM engine invocation of %s: %s".formatted(methodKey, responseMessage), transport)
                .withResponseMessage(responseMessage)
                .withEngineExceptionType(summaryLabel(httpStatus, error.getMessage()))
                .withHttpStatus(causeStatus >= 0 ? causeStatus : httpStatus);
    }

    protected static String formatResponseMessage(int httpStatus, String detail) {
        return "HTTP %d: %s".formatted(httpStatus, StringUtils.defaultString(detail));
    }

    /**
     * Prefer HTTP status for the short label when Flowable's {@code message} field does not match the status code
     * (e.g. Spring {@code 406 Not Acceptable} bodies).
     */
    protected static String summaryLabel(int httpStatus, @Nullable String errorInfoMessage) {
        if (StringUtils.isBlank(errorInfoMessage)) {
            return "HTTP " + httpStatus;
        }
        if (httpStatus == 403 && StringUtils.containsIgnoreCase(errorInfoMessage, "Forbidden")) {
            return errorInfoMessage;
        }
        if (httpStatus == 401 && StringUtils.containsIgnoreCase(errorInfoMessage, "Unauthorized")) {
            return errorInfoMessage;
        }
        if (httpStatus == 404 && StringUtils.containsIgnoreCase(errorInfoMessage, "Not found")) {
            return errorInfoMessage;
        }
        return "HTTP " + httpStatus;
    }

    protected FlowableErrorResponse readError(byte[] body) {
        if (body.length == 0) {
            return null;
        }
        try {
            return objectMapper.readValue(body, FlowableErrorResponse.class);
        } catch (Exception e) {
            log.debug("Flowable error body is not an ErrorInfo: {}", e.getMessage());
            return null;
        }
    }
}
