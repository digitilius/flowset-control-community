/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.variable;

import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.restsupport.flowable.FlowableRestVariable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FlowableVariableUtilsTest {

    @Test
    @DisplayName("Primitive variables map to Flowable REST name/type/value")
    void givenPrimitiveVariables_whenCreateRestVariables_thenTypedPayload() {
        VariableInstanceData stringVar = variable("label", "string", "Invoice");
        VariableInstanceData intVar = variable("count", "integer", 7);
        VariableInstanceData boolVar = variable("approved", "boolean", true);

        List<FlowableRestVariable> result = FlowableVariableUtils.createRestVariables(List.of(stringVar, intVar, boolVar));

        assertThat(result).hasSize(3);
        assertThat(result.get(0).getName()).isEqualTo("label");
        assertThat(result.get(0).getType()).isEqualTo("string");
        assertThat(result.get(0).getValue()).isEqualTo("Invoice");
        assertThat(result.get(1).getType()).isEqualTo("integer");
        assertThat(result.get(1).getValue()).isEqualTo(7);
        assertThat(result.get(2).getType()).isEqualTo("boolean");
        assertThat(result.get(2).getValue()).isEqualTo(true);
    }

    @Test
    @DisplayName("Date values are serialized as ISO-8601 instants")
    void givenDateVariable_whenCreateRestVariable_thenInstantString() {
        Date value = new Date(0);
        VariableInstanceData dateVar = variable("started", "date", value);

        FlowableRestVariable result = FlowableVariableUtils.createRestVariable(dateVar);

        assertThat(result.getType()).isEqualTo("date");
        assertThat(result.getValue()).isEqualTo("1970-01-01T00:00:00Z");
    }

    @Test
    @DisplayName("Unknown type id is forwarded verbatim")
    void givenUnknownTypeId_whenCreateRestVariable_thenTypeAndValueForwarded() {
        VariableInstanceData uuidVar = variable("correlationId", "uuid", "6ba7b810-9dad-11d1-80b4-00c04fd430c8");

        FlowableRestVariable result = FlowableVariableUtils.createRestVariable(uuidVar);

        assertThat(result.getType()).isEqualTo("uuid");
        assertThat(result.getValue()).isEqualTo("6ba7b810-9dad-11d1-80b4-00c04fd430c8");
    }

    @Test
    @DisplayName("JSON variables keep structured values")
    void givenJsonVariable_whenCreateRestVariable_thenValuePreserved() {
        Map<String, Object> payload = Map.of("amount", 10, "currency", "EUR");
        VariableInstanceData jsonVar = variable("order", "json", payload);

        FlowableRestVariable result = FlowableVariableUtils.createRestVariable(jsonVar);

        assertThat(result.getType()).isEqualTo("json");
        assertThat(result.getValue()).isEqualTo(payload);
    }

    @Test
    @DisplayName("Binary and serializable variables cannot be sent on start")
    void givenBinaryOrSerializable_whenCreateRestVariable_thenIllegalArgumentException() {
        assertThatThrownBy(() -> FlowableVariableUtils.createRestVariable(variable("bytes", "binary", new byte[] {1})))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("binary");
        assertThatThrownBy(() -> FlowableVariableUtils.createRestVariable(variable("obj", "serializable", "x")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("serializable");
    }

    @Test
    @DisplayName("Writable local variable includes scope local; process variable omits scope")
    void givenWritableVariables_whenCreateWritableRestVariable_thenScopeMatchesLocalFlag() throws Exception {
        VariableInstanceData local = variable("localVar", "string", "a");
        local.setLocal(true);
        VariableInstanceData global = variable("globalVar", "string", "b");
        global.setLocal(false);

        assertThat(FlowableVariableUtils.createWritableRestVariable(local).getScope())
                .isEqualTo(FlowableVariableUtils.SCOPE_LOCAL);
        assertThat(FlowableVariableUtils.createWritableRestVariable(global).getScope()).isNull();
    }

    @Test
    @DisplayName("Blank variable name fails fast")
    void givenBlankName_whenCreateRestVariable_thenIllegalArgumentException() {
        VariableInstanceData variable = variable(" ", "string", "x");

        assertThatThrownBy(() -> FlowableVariableUtils.createRestVariable(variable))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");
    }

    private static VariableInstanceData variable(String name, String type, Object value) {
        VariableInstanceData data = new VariableInstanceData();
        data.setName(name);
        data.setType(type);
        data.setValue(value);
        return data;
    }
}