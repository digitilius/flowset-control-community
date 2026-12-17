/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.util;

import io.flowset.control.entity.engine.EngineType;
import io.flowset.control.entity.variable.CamundaVariableType;
import io.flowset.control.entity.variable.FlowableVariableType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProcessVariableUtilsTest {

    @Test
    @DisplayName("Flowable resolves lowercase variable types and treats binary as binary")
    void givenFlowable_whenResolve_thenFlowableTypesUsed() {
        assertThat(ProcessVariableUtils.resolveVariableType(EngineType.FLOWABLE, "string"))
                .isEqualTo(FlowableVariableType.STRING);
        assertThat(ProcessVariableUtils.resolveVariableType(EngineType.FLOWABLE, "String")).isNull();
        assertThat(ProcessVariableUtils.getAllVariableTypes(EngineType.FLOWABLE))
                .contains(FlowableVariableType.JSON, FlowableVariableType.BINARY);
        assertThat(ProcessVariableUtils.getPrimitiveVariableTypes(EngineType.FLOWABLE))
                .contains(FlowableVariableType.INTEGER)
                .doesNotContain(FlowableVariableType.JSON, FlowableVariableType.BINARY);
        assertThat(ProcessVariableUtils.isBinaryType(EngineType.FLOWABLE, "binary")).isTrue();
        assertThat(ProcessVariableUtils.isBinaryType(EngineType.FLOWABLE, "serializable")).isTrue();
        assertThat(ProcessVariableUtils.isBinaryType(EngineType.FLOWABLE, "json")).isFalse();
    }

    @Test
    @DisplayName("Camunda variable types stay on Camunda engines")
    void givenCamunda_whenResolve_thenCamundaTypesUsed() {
        assertThat(ProcessVariableUtils.resolveVariableType(EngineType.OPERATON, "String"))
                .isEqualTo(CamundaVariableType.STRING);
        assertThat(ProcessVariableUtils.resolveVariableType(EngineType.OPERATON, "string")).isNull();
        assertThat(ProcessVariableUtils.isBinaryType(EngineType.CIB_SEVEN, "File")).isTrue();
        assertThat(ProcessVariableUtils.isBinaryType(null, "Bytes")).isTrue();
        assertThat(ProcessVariableUtils.getAllVariableTypes(EngineType.FLOWABLE))
                .doesNotContain(CamundaVariableType.STRING);
    }

    @Test
    @DisplayName("Flowable is its own family")
    void givenFlowable_whenAskFamily_thenNotCamunda() {
        assertThat(EngineType.FLOWABLE.getFamily()).isEqualTo(io.flowset.control.entity.engine.EngineFamily.FLOWABLE);
        assertThat(EngineType.FLOWABLE.isCamunda7Compatible()).isFalse();
        assertThat(EngineType.fromId("FLOWABLE")).isEqualTo(EngineType.FLOWABLE);
        assertThat(EngineType.CAMUNDA_7.isCamunda7Compatible()).isTrue();
    }
}
