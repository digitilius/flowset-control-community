/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.springframework.http.MediaType;

/**
 * Flowable 8 CMMN binary and XML resource endpoints require a wildcard {@code Accept} header; JSON-oriented
 * defaults can yield {@code 406} and XML-specific values {@code 403}.
 */
public final class FlowableCmmnResourceAcceptInterceptor implements RequestInterceptor {

    private static final String RESOURCE_DATA_PATH = "/resourcedata";
    private static final String IMAGE_PATH = "/image";
    private static final String DIAGRAM_PATH = "/diagram";

    @Override
    public void apply(RequestTemplate template) {
        if (template.path() == null) {
            return;
        }
        String path = template.path();
        if (path.contains(RESOURCE_DATA_PATH) || path.endsWith(IMAGE_PATH) || path.endsWith(DIAGRAM_PATH)) {
            template.removeHeader("Accept");
            template.header("Accept", MediaType.ALL_VALUE);
        }
    }
}