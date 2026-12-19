/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment.flowable;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class FlowableCmmnXmlPreprocessorTest {

    private FlowableCmmnXmlPreprocessor preprocessor;

    @BeforeEach
    void setUp() {
        preprocessor = new FlowableCmmnXmlPreprocessor(new FlowableDmnXmlPreprocessor());
    }

    @ParameterizedTest
    @CsvSource({
            "case.cmmn, true",
            "folder/case.cmmn11.xml, true",
            "case.cmmn.xml, true",
            "rules.dmn, false",
            "process.bpmn, false"
    })
    @DisplayName("CMMN file names are detected by extension")
    void givenFileName_whenIsCmmnFileName_thenExpected(String name, boolean expected) {
        assertThat(FlowableCmmnXmlPreprocessor.isCmmnFileName(name)).isEqualTo(expected);
    }

    @Test
    @DisplayName("Prefixed xmlns declaration is accepted as CMMN 1.1")
    void givenPrefixedXmlns_whenPrepareForDeploy_thenAccepted() {
        String xml = """
                <cmmn:definitions xmlns:cmmn="http://www.omg.org/spec/CMMN/20151109/MODEL">
                  <cmmn:case id="c"/>
                </cmmn:definitions>
                """;
        byte[] result = preprocessor.prepareForDeploy(xml.getBytes(StandardCharsets.UTF_8));
        assertThat(new String(result, StandardCharsets.UTF_8))
                .contains("xmlns:cmmn=\"http://www.omg.org/spec/CMMN/20151109/MODEL\"");
    }

    @Test
    @DisplayName("Leading XML declaration is stripped before namespace check")
    void givenXmlDeclaration_whenPrepareForDeploy_thenNamespacePreserved() {
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="http://www.omg.org/spec/CMMN/20151109/MODEL"><case id="c"/></definitions>
                """;
        byte[] result = preprocessor.prepareForDeploy(xml.getBytes(StandardCharsets.UTF_8));
        assertThat(new String(result, StandardCharsets.UTF_8))
                .startsWith("<definitions xmlns=\"http://www.omg.org/spec/CMMN/20151109/MODEL\"");
    }
}