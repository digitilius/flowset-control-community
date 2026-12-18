/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import feign.RequestTemplate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;

class FlowableCmmnResourceAcceptInterceptorTest {

    private final FlowableCmmnResourceAcceptInterceptor interceptor = new FlowableCmmnResourceAcceptInterceptor();

    @Test
    @DisplayName("JSON list request keeps default Accept unset by interceptor")
    void givenCaseDefinitionsPath_whenApply_thenAcceptNotSet() {
        RequestTemplate template = templateForPath("/cmmn-repository/case-definitions");
        interceptor.apply(template);
        assertThat(template.headers().get(HttpHeaders.ACCEPT)).isNull();
    }

    @Test
    @DisplayName("Resource endpoints use Accept */*")
    void givenResourcePaths_whenApply_thenWildcardAccept() {
        for (String path : new String[] {
                "/cmmn-repository/case-definitions/oneTaskCase:1:4/resourcedata",
                "/cmmn-repository/case-definitions/oneTaskCase:1:4/image",
                "/cmmn-runtime/case-instances/187/diagram"
        }) {
            RequestTemplate template = templateForPath(path);
            template.header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
            interceptor.apply(template);
            assertThat(template.headers().get(HttpHeaders.ACCEPT))
                    .containsExactly(MediaType.ALL_VALUE);
        }
    }

    private static RequestTemplate templateForPath(String path) {
        RequestTemplate template = new RequestTemplate();
        template.uri(path);
        return template;
    }
}