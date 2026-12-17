/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.variable.impl;

import feign.FeignException;
import feign.Request;
import feign.RequestInterceptor;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.mapper.FlowableVariableMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableRestVariable;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.variable.FlowableVariableUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FlowableVariableServiceImplWriteTest {

    private final FlowableProcessApiClient api = mock(FlowableProcessApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableVariableMapper mapper = mock(FlowableVariableMapper.class);
    private final RequestInterceptor lockAware = template -> {
    };
    private final AtomicReference<FeignClientCreationContext<?>> capturedContext = new AtomicReference<>();
    private final List<UpsertExecutionCall> executionUpserts = new ArrayList<>();
    private final List<UpsertProcessCall> processUpserts = new ArrayList<>();
    private final List<DeleteExecutionCall> executionDeletes = new ArrayList<>();
    private final List<DeleteProcessCall> processDeletes = new ArrayList<>();
    private final List<BinaryExecutionCall> executionBinaryCreates = new ArrayList<>();
    private final List<BinaryExecutionCall> executionBinaryUpdates = new ArrayList<>();
    private final List<BinaryProcessCall> processBinaryCreates = new ArrayList<>();
    private final List<BinaryProcessCall> processBinaryUpdates = new ArrayList<>();

    private BpmEngine engine;
    private FlowableVariableServiceImpl service;
    private Function<UpsertExecutionCall, RuntimeException> executionUpsertResponder;
    private Function<UpsertProcessCall, RuntimeException> processUpsertResponder;
    private Function<DeleteExecutionCall, RuntimeException> executionDeleteResponder;
    private Function<DeleteProcessCall, RuntimeException> processDeleteResponder;
    private Function<BinaryExecutionCall, RuntimeException> executionBinaryCreateResponder;
    private Function<BinaryExecutionCall, RuntimeException> executionBinaryUpdateResponder;
    private Function<BinaryProcessCall, RuntimeException> processBinaryCreateResponder;
    private Function<BinaryProcessCall, RuntimeException> processBinaryUpdateResponder;

    @BeforeEach
    void setUp() throws Exception {
        engine = mock(BpmEngine.class);
        when(engine.getBaseUrl()).thenReturn("http://localhost:8080/process-api");
        when(engineService.getSelectedEngine()).thenReturn(engine);
        when(authenticator.createLockAwareAuthInterceptor(engine)).thenReturn(lockAware);
        when(feignClientProvider.createClient(any())).thenAnswer(invocation -> {
            capturedContext.set(invocation.getArgument(0));
            return api;
        });

        executionUpserts.clear();
        processUpserts.clear();
        executionDeletes.clear();
        processDeletes.clear();
        executionBinaryCreates.clear();
        executionBinaryUpdates.clear();
        processBinaryCreates.clear();
        processBinaryUpdates.clear();
        executionUpsertResponder = call -> null;
        processUpsertResponder = call -> null;
        executionDeleteResponder = call -> null;
        processDeleteResponder = call -> null;
        executionBinaryCreateResponder = call -> null;
        executionBinaryUpdateResponder = call -> null;
        processBinaryCreateResponder = call -> null;
        processBinaryUpdateResponder = call -> null;

        when(api.upsertExecutionVariables(anyString(), any())).thenAnswer(invocation -> {
            UpsertExecutionCall call = new UpsertExecutionCall(invocation.getArgument(0), invocation.getArgument(1));
            executionUpserts.add(call);
            RuntimeException failure = executionUpsertResponder.apply(call);
            if (failure != null) {
                throw failure;
            }
            return ResponseEntity.ok().build();
        });
        when(api.upsertProcessInstanceVariables(anyString(), any())).thenAnswer(invocation -> {
            UpsertProcessCall call = new UpsertProcessCall(invocation.getArgument(0), invocation.getArgument(1));
            processUpserts.add(call);
            RuntimeException failure = processUpsertResponder.apply(call);
            if (failure != null) {
                throw failure;
            }
            return ResponseEntity.ok().build();
        });
        when(api.deleteExecutionVariable(anyString(), anyString(), any())).thenAnswer(invocation -> {
            DeleteExecutionCall call = new DeleteExecutionCall(
                    invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2));
            executionDeletes.add(call);
            RuntimeException failure = executionDeleteResponder.apply(call);
            if (failure != null) {
                throw failure;
            }
            return ResponseEntity.noContent().build();
        });
        when(api.deleteProcessInstanceVariable(anyString(), anyString(), any())).thenAnswer(invocation -> {
            DeleteProcessCall call = new DeleteProcessCall(
                    invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2));
            processDeletes.add(call);
            RuntimeException failure = processDeleteResponder.apply(call);
            if (failure != null) {
                throw failure;
            }
            return ResponseEntity.noContent().build();
        });
        when(api.createExecutionBinaryVariable(anyString(), anyString(), anyString(), any(), any()))
                .thenAnswer(invocation -> {
                    BinaryExecutionCall call = new BinaryExecutionCall(
                            invocation.getArgument(0),
                            invocation.getArgument(1),
                            invocation.getArgument(2),
                            invocation.getArgument(3),
                            invocation.getArgument(4));
                    executionBinaryCreates.add(call);
                    RuntimeException failure = executionBinaryCreateResponder.apply(call);
                    if (failure != null) {
                        throw failure;
                    }
                    return ResponseEntity.status(201).body(new FlowableRestVariable());
                });
        when(api.updateExecutionBinaryVariable(anyString(), anyString(), anyString(), anyString(), any(), any()))
                .thenAnswer(invocation -> {
                    BinaryExecutionCall call = new BinaryExecutionCall(
                            invocation.getArgument(0),
                            invocation.getArgument(1),
                            invocation.getArgument(3),
                            invocation.getArgument(4),
                            invocation.getArgument(5));
                    executionBinaryUpdates.add(call);
                    RuntimeException failure = executionBinaryUpdateResponder.apply(call);
                    if (failure != null) {
                        throw failure;
                    }
                    return ResponseEntity.ok(new FlowableRestVariable());
                });
        when(api.createProcessInstanceBinaryVariable(anyString(), anyString(), anyString(), any()))
                .thenAnswer(invocation -> {
                    BinaryProcessCall call = new BinaryProcessCall(
                            invocation.getArgument(0), invocation.getArgument(1),
                            invocation.getArgument(2), invocation.getArgument(3));
                    processBinaryCreates.add(call);
                    RuntimeException failure = processBinaryCreateResponder.apply(call);
                    if (failure != null) {
                        throw failure;
                    }
                    return ResponseEntity.status(201).body(new FlowableRestVariable());
                });
        when(api.updateProcessInstanceBinaryVariable(anyString(), anyString(), anyString(), anyString(), any()))
                .thenAnswer(invocation -> {
                    BinaryProcessCall call = new BinaryProcessCall(
                            invocation.getArgument(0), invocation.getArgument(2),
                            invocation.getArgument(3), invocation.getArgument(4));
                    processBinaryUpdates.add(call);
                    RuntimeException failure = processBinaryUpdateResponder.apply(call);
                    if (failure != null) {
                        throw failure;
                    }
                    return ResponseEntity.ok(new FlowableRestVariable());
                });

        service = new FlowableVariableServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, mapper);
    }

    @Test
    @DisplayName("Local primitive update uses execution upsert with scope local")
    void givenLocalVariable_whenUpdateVariableLocal_thenExecutionUpsertWithScope() throws Exception {
        VariableInstanceData variable = writable("amount", "integer", 10, "exec-1", true);

        service.updateVariableLocal(variable);

        assertThat(executionUpserts).singleElement().satisfies(call -> {
            assertThat(call.executionId()).isEqualTo("exec-1");
            assertThat(call.variables()).hasSize(1);
            FlowableRestVariable rest = call.variables().getFirst();
            assertThat(rest.getName()).isEqualTo("amount");
            assertThat(rest.getType()).isEqualTo("integer");
            assertThat(rest.getValue()).isEqualTo(10);
            assertThat(rest.getScope()).isEqualTo(FlowableVariableUtils.SCOPE_LOCAL);
            JsonMapper json = new JsonMapper();
            String body = json.writeValueAsString(call.variables());
            assertThat(body).contains("\"scope\":\"local\"");
        });
        assertThat(processUpserts).isEmpty();
    }

    @Test
    @DisplayName("Process-scoped update uses process instance upsert without scope")
    void givenNonLocalVariable_whenUpdateVariableLocal_thenProcessInstanceUpsertWithoutScope() throws Exception {
        VariableInstanceData variable = writable("label", "string", "ok", "pi-1", false);

        service.updateVariableLocal(variable);

        assertThat(processUpserts).singleElement().satisfies(call -> {
            assertThat(call.processInstanceId()).isEqualTo("pi-1");
            FlowableRestVariable rest = call.variables().getFirst();
            assertThat(rest.getScope()).isNull();
            JsonMapper json = new JsonMapper();
            String body = json.writeValueAsString(call.variables());
            assertThat(body).doesNotContain("\"scope\"");
        });
        assertThat(executionUpserts).isEmpty();
    }

    @Test
    @DisplayName("Null execution id fails before HTTP")
    void givenMissingExecutionId_whenUpdateVariableLocal_thenNullPointerException() {
        assertThatThrownBy(() -> service.updateVariableLocal(new VariableInstanceData()))
                .isInstanceOf(NullPointerException.class);
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Connection errors become EngineConnectionFailedException with status -1")
    void givenConnectionError_whenUpdateVariableLocal_thenEngineConnectionFailedException() {
        executionUpsertResponder = call -> new RuntimeException(new ConnectException("Connection refused"));
        VariableInstanceData variable = writable("amount", "integer", 1, "exec-1", true);

        assertThatThrownBy(() -> service.updateVariableLocal(variable))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    @Test
    @DisplayName("Local delete sends scope local on execution endpoint")
    void givenLocalVariable_whenRemoveVariableLocal_thenDeleteExecutionWithScopeLocal() {
        VariableInstanceData variable = writable("tmp", "string", "x", "exec-2", true);

        service.removeVariableLocal(variable);

        assertThat(executionDeletes).singleElement().satisfies(call -> {
            assertThat(call.executionId()).isEqualTo("exec-2");
            assertThat(call.variableName()).isEqualTo("tmp");
            assertThat(call.scope()).isEqualTo(FlowableVariableUtils.SCOPE_LOCAL);
        });
    }

    @Test
    @DisplayName("Process-scoped delete uses process instance endpoint")
    void givenNonLocalVariable_whenRemoveVariableLocal_thenDeleteProcessInstanceVariable() {
        VariableInstanceData variable = writable("global", "string", "x", "pi-9", false);

        service.removeVariableLocal(variable);

        assertThat(processDeletes).singleElement().satisfies(call -> {
            assertThat(call.processInstanceId()).isEqualTo("pi-9");
            assertThat(call.variableName()).isEqualTo("global");
            assertThat(call.scope()).isNull();
        });
    }

    @Test
    @DisplayName("Empty bulk delete is a no-op")
    void givenEmptySet_whenRemoveVariablesLocal_thenNoHttpCalls() {
        assertThatCode(() -> service.removeVariablesLocal(Set.of())).doesNotThrowAnyException();
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Bulk delete removes each variable from its execution")
    void givenMultipleVariables_whenRemoveVariablesLocal_thenDeletePerItem() {
        VariableInstanceData local = writable("local", "string", "a", "exec-a", true);
        VariableInstanceData global = writable("global", "string", "b", "pi-b", false);

        service.removeVariablesLocal(Set.of(local, global));

        assertThat(executionDeletes).hasSize(1);
        assertThat(processDeletes).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Binary upload uses execution multipart with scope when local")
    void givenBinaryFile_whenUpdateVariableBinary_thenMultipartCall(boolean local) throws Exception {
        File file = Files.createTempFile("binary", ".dat").toFile();
        Files.writeString(file.toPath(), "payload", StandardCharsets.UTF_8);
        VariableInstanceData variable = writable("doc", "binary", null, "exec-bin", local);

        service.updateVariableBinary(variable, file);

        if (local) {
            assertThat(executionBinaryCreates).singleElement().satisfies(call -> {
                assertThat(call.executionId()).isEqualTo("exec-bin");
                assertThat(call.name()).isEqualTo("doc");
                assertThat(call.type()).isEqualTo("binary");
                assertThat(call.scope()).isEqualTo(FlowableVariableUtils.SCOPE_LOCAL);
                assertThat(call.file().getBytes()).containsExactly("payload".getBytes(StandardCharsets.UTF_8));
            });
            assertThat(processBinaryCreates).isEmpty();
        } else {
            assertThat(processBinaryCreates).singleElement().satisfies(call -> {
                assertThat(call.processInstanceId()).isEqualTo("exec-bin");
                assertThat(call.type()).isEqualTo("binary");
                assertThat(call.file().getBytes()).containsExactly("payload".getBytes(StandardCharsets.UTF_8));
            });
            assertThat(executionBinaryCreates).isEmpty();
        }
    }

    @Test
    @DisplayName("Flowable 500 duplicate-variable body falls back to named PUT update")
    void givenFlowableDuplicateVariable500_whenUpdateVariableBinary_thenCreateThenUpdate() throws Exception {
        executionBinaryCreateResponder = call -> flowableDuplicateVariableException("exec-1", "blob");
        File file = Files.createTempFile("binary", ".dat").toFile();
        Files.writeString(file.toPath(), "v2", StandardCharsets.UTF_8);
        VariableInstanceData variable = writable("blob", "binary", null, "exec-1", true);

        service.updateVariableBinary(variable, file);

        assertThat(executionBinaryCreates).hasSize(1);
        assertThat(executionBinaryUpdates).singleElement().satisfies(call -> {
            assertThat(call.executionId()).isEqualTo("exec-1");
            assertThat(call.variableName()).isEqualTo("blob");
        });
    }

    @Test
    @DisplayName("Binary create conflict falls back to named PUT update")
    void givenExistingBinary_whenUpdateVariableBinary_thenCreateThenUpdate() throws Exception {
        executionBinaryCreateResponder = call -> conflictException();
        File file = Files.createTempFile("binary", ".dat").toFile();
        Files.writeString(file.toPath(), "v2", StandardCharsets.UTF_8);
        VariableInstanceData variable = writable("blob", "binary", null, "exec-1", true);

        service.updateVariableBinary(variable, file);

        assertThat(executionBinaryCreates).hasSize(1);
        assertThat(executionBinaryUpdates).singleElement().satisfies(call -> {
            assertThat(call.executionId()).isEqualTo("exec-1");
            assertThat(call.variableName()).isEqualTo("blob");
        });
    }

    @Test
    @DisplayName("No engine selected propagates from client creation")
    void givenNoEngine_whenRemoveVariablesLocal_thenEngineNotSelectedException() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThatThrownBy(() -> service.removeVariablesLocal(Set.of(writable("x", "string", "1", "e", true))))
                .isInstanceOf(EngineNotSelectedException.class);
    }

    private static RuntimeException conflictException() {
        Request request = Request.create(Request.HttpMethod.POST, "/runtime/executions/e/variables",
                Collections.emptyMap(), null, StandardCharsets.UTF_8, null);
        return FeignException.errorStatus("createExecutionBinaryVariable", feign.Response.builder()
                .status(409)
                .reason("Conflict")
                .request(request)
                .headers(Collections.emptyMap())
                .build());
    }

    private static RuntimeException flowableDuplicateVariableException(String executionId, String variableName) {
        Request request = Request.create(Request.HttpMethod.POST, "/runtime/executions/" + executionId + "/variables",
                Collections.emptyMap(), null, StandardCharsets.UTF_8, null);
        String body = ("{\"message\":\"Internal server error\",\"exception\":\"Variable '%s' is already present "
                + "on execution '%s'.\"}").formatted(variableName, executionId);
        feign.Response response = feign.Response.builder()
                .status(500)
                .reason("Internal Server Error")
                .request(request)
                .headers(Collections.emptyMap())
                .body(body, StandardCharsets.UTF_8)
                .build();
        Exception decoded = new FlowableFeignErrorDecoder()
                .decode("FlowableProcessApiClient#createExecutionBinaryVariable", response);
        if (decoded instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        throw new RuntimeException(decoded);
    }

    private static VariableInstanceData writable(String name, String type, Object value, String executionId,
                                                 boolean local) {
        VariableInstanceData data = new VariableInstanceData();
        data.setName(name);
        data.setType(type);
        data.setValue(value);
        data.setExecutionId(executionId);
        data.setLocal(local);
        return data;
    }

    private record UpsertExecutionCall(String executionId, List<FlowableRestVariable> variables) {
    }

    private record UpsertProcessCall(String processInstanceId, List<FlowableRestVariable> variables) {
    }

    private record DeleteExecutionCall(String executionId, String variableName, String scope) {
    }

    private record DeleteProcessCall(String processInstanceId, String variableName, String scope) {
    }

    private record BinaryExecutionCall(String executionId, String variableName, String name, String type,
                                       String scope, MultipartFile file) {

        BinaryExecutionCall(String executionId, String name, String type, String scope, MultipartFile file) {
            this(executionId, name, name, type, scope, file);
        }
    }

    private record BinaryProcessCall(String processInstanceId, String name, String type, MultipartFile file) {
    }
}