/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class FlowableDmnUrlsTest {

    @ParameterizedTest
    @CsvSource({
            "http://localhost:8080/process-api, http://localhost:8080/dmn-api",
            "http://localhost:8080/process-api/, http://localhost:8080/dmn-api",
            "http://127.0.0.1:8085/process-api, http://127.0.0.1:8085/dmn-api",
            "http://host/flowable-rest/service, http://host/flowable-rest/dmn-api",
            "http://host/flowable-rest/service/, http://host/flowable-rest/dmn-api"
    })
    @DisplayName("Known process API suffixes map to sibling dmn-api path")
    void givenProcessBaseUrl_whenDmnBaseUrl_thenSiblingDmnApi(String processUrl, String expectedDmnUrl) {
        assertThat(FlowableDmnUrls.dmnBaseUrl(processUrl)).isEqualTo(expectedDmnUrl);
    }

    @Test
    @DisplayName("Unknown path appends dmn-api next to parent segment")
    void givenUnknownBase_whenDmnBaseUrl_thenParentPlusDmnApi() {
        assertThat(FlowableDmnUrls.dmnBaseUrl("http://proxy/engine/bpmn"))
                .isEqualTo("http://proxy/engine/dmn-api");
    }

    @Test
    @DisplayName("Blank input yields null")
    void givenBlank_whenDmnBaseUrl_thenNull() {
        assertThat(FlowableDmnUrls.dmnBaseUrl(null)).isNull();
        assertThat(FlowableDmnUrls.dmnBaseUrl("  ")).isNull();
    }
}