/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.springframework.http.MediaType;

/**
 * Flowable 8 DMN {@code /resourcedata} rejects {@code Accept: application/xml} ({@code 403}) and JSON-oriented
 * defaults can yield {@code 406}; a wildcard {@code Accept} ({@link MediaType#ALL_VALUE}) is accepted and still returns DMN XML.
 */
public final class FlowableDmnResourceAcceptInterceptor implements RequestInterceptor {

    private static final String RESOURCE_DATA_PATH = "/resourcedata";

    @Override
    public void apply(RequestTemplate template) {
        if (template.path() != null && template.path().contains(RESOURCE_DATA_PATH)) {
            template.removeHeader("Accept");
            template.header("Accept", MediaType.ALL_VALUE);
        }
    }
}