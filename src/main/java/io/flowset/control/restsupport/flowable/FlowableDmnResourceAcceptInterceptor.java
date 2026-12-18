/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.springframework.http.MediaType;

/**
 * Flowable DMN {@code /resourcedata} endpoints require an XML-friendly {@code Accept} header; the default Feign
 * JSON-oriented Accept causes {@code 406 Not Acceptable}.
 */
public final class FlowableDmnResourceAcceptInterceptor implements RequestInterceptor {

    private static final String RESOURCE_DATA_PATH = "/resourcedata";

    @Override
    public void apply(RequestTemplate template) {
        if (template.path() != null && template.path().contains(RESOURCE_DATA_PATH)) {
            template.removeHeader("Accept");
            template.header("Accept", MediaType.APPLICATION_XML_VALUE);
        }
    }
}