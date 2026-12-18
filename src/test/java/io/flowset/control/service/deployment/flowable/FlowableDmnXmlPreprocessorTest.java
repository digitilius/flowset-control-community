/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment.flowable;

import io.flowset.control.exception.RemoteProcessEngineException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FlowableDmnXmlPreprocessorTest {

    private FlowableDmnXmlPreprocessor preprocessor;

    @BeforeEach
    void setUp() {
        preprocessor = new FlowableDmnXmlPreprocessor();
    }

    @Test
    @DisplayName("Leading XML comment before definitions is stripped before deploy")
    void givenLeadingComment_whenPrepare_thenCommentRemovedAndDmn13Accepted() {
        byte[] raw = """
                <!-- header -->
                <?xml version="1.0"?>
                <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="d1"/>
                """.getBytes(StandardCharsets.UTF_8);

        byte[] prepared = preprocessor.prepareForDeploy(raw);
        String text = new String(prepared, StandardCharsets.UTF_8);

        assertThat(text).doesNotContain("<!-- header -->");
        assertThat(text.stripLeading()).startsWith("<definitions");
        assertThat(text).contains(FlowableDmnXmlPreprocessor.DMN_13_NAMESPACE);
    }

    @Test
    @DisplayName("DMN 1.1 namespace is rejected with a clear message")
    void givenDmn11Namespace_whenPrepare_thenFailsWithClearMessage() {
        byte[] raw = """
                <definitions xmlns="http://www.omg.org/spec/DMN/20151101/dmn.xsd" id="d1"/>
                """.getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> preprocessor.prepareForDeploy(raw))
                .isInstanceOf(RemoteProcessEngineException.class)
                .hasMessageContaining("DMN 1.3")
                .hasMessageContaining(FlowableDmnXmlPreprocessor.DMN_13_NAMESPACE);
    }

    @Test
    @DisplayName("isDmnFileName matches .dmn extension case-insensitively")
    void isDmnFileName() {
        assertThat(FlowableDmnXmlPreprocessor.isDmnFileName("folder/Credit.DMN")).isTrue();
        assertThat(FlowableDmnXmlPreprocessor.isDmnFileName("process.bpmn")).isFalse();
    }
}