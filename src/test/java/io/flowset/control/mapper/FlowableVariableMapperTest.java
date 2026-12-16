/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.variable.HistoricVariableInstanceData;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.restsupport.flowable.FlowableRestVariable;
import io.flowset.control.restsupport.flowable.FlowableVariableInstanceResponse;
import io.flowset.control.service.variable.FlowableVariableIdCodec;
import io.jmix.core.Metadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableVariableMapperTest {

    private FlowableVariableMapper mapper;

    @BeforeEach
    void setUp() {
        Metadata metadata = mock(Metadata.class);
        when(metadata.create(VariableInstanceData.class)).thenAnswer(invocation -> new VariableInstanceData());
        when(metadata.create(HistoricVariableInstanceData.class))
                .thenAnswer(invocation -> new HistoricVariableInstanceData());
        mapper = new FlowableVariableMapperImpl();
        mapper.metadata = metadata;
    }

    @Test
    @DisplayName("Runtime response maps composite id, real variableInstanceId, nested variable fields and execution id")
    void givenRuntimeVariable_whenMap_thenFieldsMapped() {
        FlowableVariableInstanceResponse source = response("var-1", "pi-1", null, "exec-1", "amount", "integer", 42);

        VariableInstanceData result = mapper.toVariableInstanceData(source);

        assertThat(result).isNotNull();
        assertThat(result.getId()).startsWith(FlowableVariableIdCodec.PREFIX);
        FlowableVariableIdCodec.FlowableVariableId decoded = FlowableVariableIdCodec.decode(result.getId());
        assertThat(decoded).isEqualTo(new FlowableVariableIdCodec.FlowableVariableId(
                FlowableVariableIdCodec.SCOPE_EXECUTION, "exec-1", "amount", "var-1"));
        assertThat(result.getVariableInstanceId()).isEqualTo("var-1");
        assertThat(result.getName()).isEqualTo("amount");
        assertThat(result.getType()).isEqualTo("integer");
        assertThat(result.getValue()).isEqualTo(42);
        assertThat(result.getExecutionId()).isEqualTo("exec-1");
        assertThat(result.getActivityInstanceId()).isNull();
        assertThat(result.getErrorMessage()).isNull();
        assertThat(result.getValueInfo()).isNull();
    }

    @Test
    @DisplayName("Local flag is false for process-root scope, true for execution-local and task-local scopes")
    void givenScopes_whenMap_thenLocalFlagDerived() {
        FlowableVariableInstanceResponse global = response("var-1", "pi-1", null, "pi-1", "a", "string", "x");
        FlowableVariableInstanceResponse executionLocal =
                response("var-2", "pi-1", null, "exec-1", "b", "string", "x");
        FlowableVariableInstanceResponse taskLocal =
                response("var-3", "pi-1", "task-1", "exec-1", "c", "string", "x");

        assertThat(mapper.toVariableInstanceData(global).getLocal()).isFalse();
        assertThat(mapper.toVariableInstanceData(executionLocal).getLocal()).isTrue();
        assertThat(mapper.toVariableInstanceData(taskLocal).getLocal()).isTrue();

        FlowableVariableInstanceResponse processOnly = response("var-4", "pi-1", null, null, "d", "string", "x");
        VariableInstanceData processOnlyResult = mapper.toVariableInstanceData(processOnly);
        assertThat(processOnlyResult.getLocal()).isFalse();
        assertThat(FlowableVariableIdCodec.decode(processOnlyResult.getId()).scopeType())
                .isEqualTo(FlowableVariableIdCodec.SCOPE_PROCESS);
        assertThat(FlowableVariableIdCodec.decode(processOnlyResult.getId()).scopeId()).isEqualTo("pi-1");
    }

    @Test
    @DisplayName("Task scope composite id uses taskId as scope id")
    void givenTaskVariable_whenMap_thenTaskScopeEncoded() {
        FlowableVariableInstanceResponse source = response("var-3", "pi-1", "task-1", "exec-1", "c", "string", "x");

        FlowableVariableIdCodec.FlowableVariableId decoded =
                FlowableVariableIdCodec.decode(mapper.toVariableInstanceData(source).getId());

        assertThat(decoded).isEqualTo(new FlowableVariableIdCodec.FlowableVariableId(
                FlowableVariableIdCodec.SCOPE_TASK, "task-1", "c", "var-3"));
    }

    @Test
    @DisplayName("Numeric and boolean values are normalized to Java types")
    void givenPrimitiveValues_whenMap_thenNormalized() {
        assertThat(mapper.toVariableInstanceData(response("v", "pi", null, "e", "n", "integer", 7)).getValue())
                .isEqualTo(7);
        assertThat(mapper.toVariableInstanceData(response("v", "pi", null, "e", "n", "short", 12)).getValue())
                .isEqualTo((short) 12);
        assertThat(mapper.toVariableInstanceData(response("v", "pi", null, "e", "n", "long", 123)).getValue())
                .isEqualTo(123L);
        assertThat(mapper.toVariableInstanceData(response("v", "pi", null, "e", "n", "double", 12)).getValue())
                .isEqualTo(12.0d);
        assertThat(mapper.toVariableInstanceData(response("v", "pi", null, "e", "n", "boolean", true)).getValue())
                .isEqualTo(true);
    }

    @Test
    @DisplayName("String, instant, localDate and localDateTime values stay strings")
    void givenStringAndTemporalTypes_whenMap_thenValuesUnchanged() {
        assertThat(mapper.toVariableInstanceData(response("v", "pi", null, "e", "s", "string", "text")).getValue())
                .isEqualTo("text");
        assertThat(mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "i", "instant", "2024-01-01T10:00:00Z")).getValue())
                .isEqualTo("2024-01-01T10:00:00Z");
        assertThat(mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "d", "localDate", "2024-01-01")).getValue())
                .isEqualTo("2024-01-01");
        assertThat(mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "dt", "localDateTime", "2024-01-01T10:00:00")).getValue())
                .isEqualTo("2024-01-01T10:00:00");
    }

    @Test
    @DisplayName("Date with Z and offset is mapped to Date in UTC instant; invalid and blank become null")
    void givenDates_whenMap_thenConvertedOrNull() {
        Object z = mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "d", "date", "2024-01-01T10:00:00Z")).getValue();
        Object offset = mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "d", "date", "2024-01-01T12:00:00+02:00")).getValue();

        assertThat(z).isInstanceOf(java.util.Date.class);
        assertThat(((java.util.Date) z).toInstant()).isEqualTo(Instant.parse("2024-01-01T10:00:00Z"));
        assertThat(((java.util.Date) offset).toInstant()).isEqualTo(Instant.parse("2024-01-01T10:00:00Z"));
        assertThat(mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "d", "date", "not-a-date")).getValue()).isNull();
        assertThat(mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "d", "date", " ")).getValue()).isNull();
    }

    @Test
    @DisplayName("Json maps and lists become compact JSON text; string json stays unchanged")
    void givenJsonValues_whenMap_thenCompactJsonText() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("a", 1);
        map.put("b", List.of("x", "y"));
        Object mapValue = mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "j", "json", map)).getValue();
        Object listValue = mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "j", "json", List.of(1, 2))).getValue();
        Object stringValue = mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "j", "json", "{\"a\": 1}")).getValue();

        assertThat(mapValue).isEqualTo("{\"a\":1,\"b\":[\"x\",\"y\"]}");
        assertThat(listValue).isEqualTo("[1,2]");
        assertThat(stringValue).isEqualTo("{\"a\": 1}");
    }

    @Test
    @DisplayName("Binary and serializable keep raw type with null value even if a value is present")
    void givenBinaryTypes_whenMap_thenValueNullAndTypeKept() {
        FlowableVariableInstanceResponse binary = response("v", "pi", null, "e", "b", "binary", null);
        binary.getVariable().setValueUrl("http://localhost/process-api/runtime/variable-instances/v/data");
        FlowableVariableInstanceResponse serializable = response("v", "pi", null, "e", "s", "serializable", null);

        VariableInstanceData binaryResult = mapper.toVariableInstanceData(binary);
        assertThat(binaryResult.getType()).isEqualTo("binary");
        assertThat(binaryResult.getValue()).isNull();
        assertThat(binaryResult.getValueInfo()).isNull();

        VariableInstanceData serializableResult = mapper.toVariableInstanceData(serializable);
        assertThat(serializableResult.getType()).isEqualTo("serializable");
        assertThat(serializableResult.getValue()).isNull();
    }

    @Test
    @DisplayName("Unknown types and null type with a value keep raw type and convert value to String")
    void givenUnknownTypes_whenMap_thenRawTypeKeptAndValueStringified() {
        VariableInstanceData uuid = mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "u", "uuid", "550e8400-e29b-41d4-a716-446655440000"));
        VariableInstanceData bigDecimal = mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "bd", "bigDecimal", 12.34d));
        VariableInstanceData bigInteger = mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "bi", "bigInteger", 1234567890123L));
        VariableInstanceData nullType = mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "nt", null, 99));
        VariableInstanceData nullTypeMap = mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "ntm", null, Map.of("k", "v")));

        assertThat(uuid.getType()).isEqualTo("uuid");
        assertThat(uuid.getValue()).isEqualTo("550e8400-e29b-41d4-a716-446655440000");
        assertThat(bigDecimal.getType()).isEqualTo("bigDecimal");
        assertThat(bigDecimal.getValue()).isEqualTo("12.34");
        assertThat(bigInteger.getType()).isEqualTo("bigInteger");
        assertThat(bigInteger.getValue()).isEqualTo("1234567890123");
        assertThat(nullType.getType()).isNull();
        assertThat(nullType.getValue()).isEqualTo("99");
        assertThat(nullTypeMap.getType()).isNull();
        assertThat(nullTypeMap.getValue()).isEqualTo("{\"k\":\"v\"}");
    }

    @Test
    @DisplayName("Null value and null variable yield null type and value")
    void givenNullValueOrVariable_whenMap_thenTypeAndValueNull() {
        VariableInstanceData nullValue = mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "x", "string", null));
        VariableInstanceData nullTypeAndValue = mapper.toVariableInstanceData(
                response("v", "pi", null, "e", "x", null, null));
        FlowableVariableInstanceResponse noVariable = new FlowableVariableInstanceResponse();
        noVariable.setId("var-9");
        noVariable.setProcessInstanceId("pi-1");
        VariableInstanceData noVariableResult = mapper.toVariableInstanceData(noVariable);

        assertThat(nullValue.getType()).isNull();
        assertThat(nullValue.getValue()).isNull();
        assertThat(nullTypeAndValue.getType()).isNull();
        assertThat(nullTypeAndValue.getValue()).isNull();
        assertThat(noVariableResult.getName()).isNull();
        assertThat(noVariableResult.getType()).isNull();
        assertThat(noVariableResult.getValue()).isNull();
        assertThat(noVariableResult.getVariableInstanceId()).isEqualTo("var-9");
    }

    @Test
    @DisplayName("Null source maps to null")
    void givenNullSource_whenMap_thenNull() {
        assertThat(mapper.toVariableInstanceData(null)).isNull();
        assertThat(mapper.toHistoricVariableInstanceData(null)).isNull();
    }

    @Test
    @DisplayName("Historic response maps id and historicVariableInstanceId to the same composite id and copies fields")
    void givenHistoricVariable_whenMap_thenCompositeIdAndFieldsMapped() {
        FlowableVariableInstanceResponse source =
                response("var-1", "pi-1", null, "exec-1", "amount", "integer", 42);

        HistoricVariableInstanceData result = mapper.toHistoricVariableInstanceData(source);

        assertThat(result).isNotNull();
        assertThat(result.getId()).startsWith(FlowableVariableIdCodec.PREFIX);
        assertThat(result.getHistoricVariableInstanceId()).isEqualTo(result.getId());
        FlowableVariableIdCodec.FlowableVariableId decoded = FlowableVariableIdCodec.decode(result.getId());
        assertThat(decoded).isEqualTo(new FlowableVariableIdCodec.FlowableVariableId(
                FlowableVariableIdCodec.SCOPE_EXECUTION, "exec-1", "amount", "var-1"));
        assertThat(result.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(result.getTaskId()).isNull();
        assertThat(result.getExecutionId()).isEqualTo("exec-1");
        assertThat(result.getName()).isEqualTo("amount");
        assertThat(result.getType()).isEqualTo("integer");
        assertThat(result.getValue()).isEqualTo(42);
        assertThat(result.getCreateTime()).isNull();
        assertThat(result.getValueInfo()).isNull();
        assertThat(result.getProcessDefinitionId()).isNull();
        assertThat(result.getProcessDefinitionKey()).isNull();
        assertThat(result.getActivityInstanceId()).isNull();
        assertThat(result.getTenantId()).isNull();
        assertThat(result.getState()).isNull();
        assertThat(result.getErrorMessage()).isNull();
        assertThat(result.getRemovalTime()).isNull();
        assertThat(result.getRootProcessInstanceId()).isNull();
    }

    @Test
    @DisplayName("Historic task and process scopes encode the matching scope type and id")
    void givenHistoricScopes_whenMap_thenScopeEncoded() {
        FlowableVariableInstanceResponse task =
                response("var-3", "pi-1", "task-1", "exec-1", "c", "string", "x");
        FlowableVariableInstanceResponse process =
                response("var-4", "pi-1", null, null, "d", "string", "x");

        assertThat(FlowableVariableIdCodec.decode(
                mapper.toHistoricVariableInstanceData(task).getHistoricVariableInstanceId()))
                .isEqualTo(new FlowableVariableIdCodec.FlowableVariableId(
                        FlowableVariableIdCodec.SCOPE_TASK, "task-1", "c", "var-3"));
        assertThat(FlowableVariableIdCodec.decode(
                mapper.toHistoricVariableInstanceData(process).getHistoricVariableInstanceId()))
                .isEqualTo(new FlowableVariableIdCodec.FlowableVariableId(
                        FlowableVariableIdCodec.SCOPE_PROCESS, "pi-1", "d", "var-4"));
    }

    @Test
    @DisplayName("Historic values use the same conversions as runtime values")
    void givenHistoricValues_whenMap_thenConvertedLikeRuntime() {
        assertThat(mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "s", "string", "text")).getValue()).isEqualTo("text");
        assertThat(mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "n", "integer", 7)).getValue()).isEqualTo(7);
        assertThat(mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "n", "short", 12)).getValue()).isEqualTo((short) 12);
        assertThat(mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "n", "long", 123)).getValue()).isEqualTo(123L);
        assertThat(mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "n", "double", 12)).getValue()).isEqualTo(12.0d);
        assertThat(mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "n", "boolean", true)).getValue()).isEqualTo(true);

        Object date = mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "d", "date", "2024-01-01T10:00:00Z")).getValue();
        assertThat(date).isInstanceOf(java.util.Date.class);
        assertThat(((java.util.Date) date).toInstant()).isEqualTo(Instant.parse("2024-01-01T10:00:00Z"));
        assertThat(mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "d", "date", "not-a-date")).getValue()).isNull();
        assertThat(mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "i", "instant", "2024-01-01T10:00:00Z")).getValue())
                .isEqualTo("2024-01-01T10:00:00Z");
        assertThat(mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "ld", "localDate", "2024-01-01")).getValue())
                .isEqualTo("2024-01-01");
        assertThat(mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "ldt", "localDateTime", "2024-01-01T10:00:00")).getValue())
                .isEqualTo("2024-01-01T10:00:00");
    }

    @Test
    @DisplayName("Historic json values become compact JSON text; binary values stay null; unknown types stay raw and stringified")
    void givenHistoricJsonBinaryAndUnknownValues_whenMap_thenExpectedConversion() {
        Object json = mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "j", "json", Map.of("a", 1))).getValue();
        assertThat(json).isEqualTo("{\"a\":1}");

        FlowableVariableInstanceResponse binary = response("v", "pi", null, "e", "b", "binary", null);
        HistoricVariableInstanceData binaryResult = mapper.toHistoricVariableInstanceData(binary);
        assertThat(binaryResult.getType()).isEqualTo("binary");
        assertThat(binaryResult.getValue()).isNull();

        FlowableVariableInstanceResponse serializable = response("v", "pi", null, "e", "s", "serializable", null);
        HistoricVariableInstanceData serializableResult = mapper.toHistoricVariableInstanceData(serializable);
        assertThat(serializableResult.getType()).isEqualTo("serializable");
        assertThat(serializableResult.getValue()).isNull();

        HistoricVariableInstanceData uuid = mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "u", "uuid", "550e8400-e29b-41d4-a716-446655440000"));
        HistoricVariableInstanceData bigDecimal = mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "bd", "bigDecimal", 12.34d));
        HistoricVariableInstanceData bigInteger = mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "bi", "bigInteger", 1234567890123L));
        HistoricVariableInstanceData nullType = mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "nt", null, 99));

        assertThat(uuid.getType()).isEqualTo("uuid");
        assertThat(uuid.getValue()).isEqualTo("550e8400-e29b-41d4-a716-446655440000");
        assertThat(bigDecimal.getType()).isEqualTo("bigDecimal");
        assertThat(bigDecimal.getValue()).isEqualTo("12.34");
        assertThat(bigInteger.getType()).isEqualTo("bigInteger");
        assertThat(bigInteger.getValue()).isEqualTo("1234567890123");
        assertThat(nullType.getType()).isNull();
        assertThat(nullType.getValue()).isEqualTo("99");
    }

    @Test
    @DisplayName("Historic null value yields null type and value and absent variable yields null fields")
    void givenHistoricNullValueOrVariable_whenMap_thenTypeAndValueNull() {
        HistoricVariableInstanceData nullValue = mapper.toHistoricVariableInstanceData(
                response("v", "pi", null, "e", "x", "string", null));
        assertThat(nullValue.getType()).isNull();
        assertThat(nullValue.getValue()).isNull();

        FlowableVariableInstanceResponse noVariable = new FlowableVariableInstanceResponse();
        noVariable.setId("var-9");
        noVariable.setProcessInstanceId("pi-1");
        HistoricVariableInstanceData noVariableResult = mapper.toHistoricVariableInstanceData(noVariable);
        assertThat(noVariableResult.getName()).isNull();
        assertThat(noVariableResult.getType()).isNull();
        assertThat(noVariableResult.getValue()).isNull();
        assertThat(noVariableResult.getHistoricVariableInstanceId()).isEqualTo(noVariableResult.getId());
        assertThat(FlowableVariableIdCodec.decode(noVariableResult.getId()).realId()).isEqualTo("var-9");
    }

    private static FlowableVariableInstanceResponse response(String id, String processInstanceId, String taskId,
                                                             String executionId, String name, String type,
                                                             Object value) {
        FlowableRestVariable variable = new FlowableRestVariable();
        variable.setName(name);
        variable.setType(type);
        variable.setValue(value);
        FlowableVariableInstanceResponse response = new FlowableVariableInstanceResponse();
        response.setId(id);
        response.setProcessInstanceId(processInstanceId);
        response.setTaskId(taskId);
        response.setExecutionId(executionId);
        response.setVariable(variable);
        return response;
    }
}
