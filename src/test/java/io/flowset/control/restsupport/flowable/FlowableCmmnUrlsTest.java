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

class FlowableCmmnUrlsTest {

    @ParameterizedTest
    @CsvSource({
            "http://localhost:8080/process-api, http://localhost:8080/cmmn-api",
            "http://localhost:8080/process-api/, http://localhost:8080/cmmn-api",
            "http://host/flowable-rest/service, http://host/flowable-rest/cmmn-api",
            "http://host/flowable-rest/service/, http://host/flowable-rest/cmmn-api"
    })
    @DisplayName("Known process API suffixes map to sibling cmmn-api path")
    void givenProcessBaseUrl_whenCmmnBaseUrl_thenSiblingCmmnApi(String processUrl, String expectedCmmnUrl) {
        assertThat(FlowableCmmnUrls.cmmnBaseUrl(processUrl)).isEqualTo(expectedCmmnUrl);
    }

    @Test
    @DisplayName("Unknown path appends cmmn-api next to parent segment")
    void givenUnknownBase_whenCmmnBaseUrl_thenParentPlusCmmnApi() {
        assertThat(FlowableCmmnUrls.cmmnBaseUrl("http://proxy/engine/bpmn"))
                .isEqualTo("http://proxy/engine/cmmn-api");
    }

    @Test
    @DisplayName("Blank input yields null")
    void givenBlank_whenCmmnBaseUrl_thenNull() {
        assertThat(FlowableCmmnUrls.cmmnBaseUrl(null)).isNull();
        assertThat(FlowableCmmnUrls.cmmnBaseUrl("  ")).isNull();
    }
}