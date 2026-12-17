/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.usertask.impl;

import feign.RequestInterceptor;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableTaskMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableTask;
import io.flowset.control.restsupport.flowable.FlowableTaskActionRequest;
import io.flowset.control.restsupport.flowable.FlowableTaskUpdateRequest;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

import java.net.ConnectException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FlowableUserTaskServiceImplWriteTest {

    private final FlowableProcessApiClient api = mock(FlowableProcessApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableTaskMapper taskMapper = mock(FlowableTaskMapper.class);
    private final RequestInterceptor lockAware = template -> {
    };
    private final AtomicReference<FeignClientCreationContext<?>> capturedContext = new AtomicReference<>();
    private final List<AssigneeCall> assigneeCalls = new ArrayList<>();
    private final List<CompleteCall> completeCalls = new ArrayList<>();

    private BpmEngine engine;
    private FlowableUserTaskServiceImpl service;
    private Function<AssigneeCall, RuntimeException> assigneeResponder;
    private Function<CompleteCall, RuntimeException> completeResponder;

    @BeforeEach
    void setUp() {
        engine = mock(BpmEngine.class);
        when(engine.getBaseUrl()).thenReturn("http://localhost:8080/process-api");
        when(engineService.getSelectedEngine()).thenReturn(engine);
        when(authenticator.createLockAwareAuthInterceptor(engine)).thenReturn(lockAware);
        when(feignClientProvider.createClient(any())).thenAnswer(invocation -> {
            capturedContext.set(invocation.getArgument(0));
            return api;
        });

        assigneeCalls.clear();
        completeCalls.clear();
        assigneeResponder = call -> null;
        completeResponder = call -> null;

        when(api.updateTask(anyString(), any())).thenAnswer(invocation -> {
            AssigneeCall call = new AssigneeCall(invocation.getArgument(0), invocation.getArgument(1));
            assigneeCalls.add(call);
            RuntimeException failure = assigneeResponder.apply(call);
            if (failure != null) {
                throw failure;
            }
            FlowableTask task = new FlowableTask();
            task.setId(call.taskId());
            task.setAssignee(call.request().getAssignee());
            return ResponseEntity.ok(task);
        });
        when(api.executeTaskAction(anyString(), any())).thenAnswer(invocation -> {
            CompleteCall call = new CompleteCall(invocation.getArgument(0), invocation.getArgument(1));
            completeCalls.add(call);
            RuntimeException failure = completeResponder.apply(call);
            if (failure != null) {
                throw failure;
            }
            return ResponseEntity.ok().build();
        });

        service = new FlowableUserTaskServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, taskMapper);
    }

    @Test
    @DisplayName("Set assignee sends PUT with normalized assignee and serializes null on unassign")
    void givenNewAssignee_whenSetAssignee_thenPutWithAssignee() throws Exception {
        service.setAssignee("task-1", "manager");

        assertThat(assigneeCalls).singleElement().satisfies(call -> {
            assertThat(call.taskId()).isEqualTo("task-1");
            assertThat(call.request().getAssignee()).isEqualTo("manager");
            JsonMapper json = new JsonMapper();
            String body = json.writeValueAsString(call.request());
            assertThat(body).contains("\"assignee\":\"manager\"");
        });
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", "\t"})
    @DisplayName("Blank assignee is sent as JSON null for unassign")
    void givenBlankAssignee_whenSetAssignee_thenNullInRequest(String blank) throws Exception {
        service.setAssignee("task-2", blank);

        assertThat(assigneeCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getAssignee()).isNull();
            JsonMapper json = new JsonMapper();
            String body = json.writeValueAsString(call.request());
            assertThat(body).contains("\"assignee\":null");
        });
    }

    @Test
    @DisplayName("Complete without variables sends action only")
    void givenNoVariables_whenComplete_thenActionWithoutVariables() throws Exception {
        service.completeTaskById("task-3", List.of());

        assertThat(completeCalls).singleElement().satisfies(call -> {
            assertThat(call.taskId()).isEqualTo("task-3");
            assertThat(call.request().getAction()).isEqualTo("complete");
            assertThat(call.request().getVariables()).isNull();
            JsonMapper json = new JsonMapper();
            String body = json.writeValueAsString(call.request());
            assertThat(body).doesNotContain("variables");
        });
    }

    @Test
    @DisplayName("Complete with variables maps types and values")
    void givenVariables_whenComplete_thenActionAndVariablesSent() throws Exception {
        VariableInstanceData amount = variable("amount", "integer", 7);
        VariableInstanceData started = variable("started", "date", new Date(0));
        VariableInstanceData label = variable("label", "string", "OK");

        service.completeTaskById("task-4", List.of(amount, started, label));

        assertThat(completeCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getAction()).isEqualTo("complete");
            assertThat(call.request().getVariables()).hasSize(3);
            JsonMapper json = new JsonMapper();
            String body = json.writeValueAsString(call.request());
            assertThat(body).contains("\"action\":\"complete\"");
            assertThat(body).contains("\"name\":\"amount\"");
            assertThat(body).contains("\"type\":\"integer\"");
        });
    }

    @Test
    @DisplayName("Binary variable on complete fails fast before HTTP")
    void givenBinaryVariable_whenComplete_thenIllegalArgumentExceptionAndNoHttp() {
        VariableInstanceData binary = variable("payload", "binary", new byte[] {1});

        assertThatThrownBy(() -> service.completeTaskById("task-5", List.of(binary)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("binary");
        verify(api, never()).executeTaskAction(anyString(), any());
    }

    @Test
    @DisplayName("No selected engine propagates EngineNotSelectedException without HTTP")
    void givenNoSelectedEngine_whenWrites_thenEngineNotSelectedAndNoHttp() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThatThrownBy(() -> service.setAssignee("task-1", "x"))
                .isInstanceOf(EngineNotSelectedException.class);
        assertThatThrownBy(() -> service.completeTaskById("task-1", List.of()))
                .isInstanceOf(EngineNotSelectedException.class);
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Connection error on assignee maps to EngineConnectionFailedException with code -1")
    void givenConnectionFailure_whenSetAssignee_thenConnectionException() {
        assigneeResponder = call -> connectionFailure();

        assertThatThrownBy(() -> service.setAssignee("task-1", "x"))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    @Test
    @DisplayName("Connection error on complete maps to EngineConnectionFailedException with code -1")
    void givenConnectionFailure_whenComplete_thenConnectionException() {
        completeResponder = call -> connectionFailure();

        assertThatThrownBy(() -> service.completeTaskById("task-1", List.of()))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    @Test
    @DisplayName("Remote engine errors on assignee propagate")
    void givenNotFound_whenSetAssignee_thenPropagatesRemoteException() {
        RemoteProcessEngineException failure = remoteNotFound();
        assigneeResponder = call -> failure;

        assertThatThrownBy(() -> service.setAssignee("missing", "x")).isSameAs(failure);
    }

    @Test
    @DisplayName("Remote engine errors on complete propagate")
    void givenNotFound_whenComplete_thenPropagatesRemoteException() {
        RemoteProcessEngineException failure = remoteNotFound();
        completeResponder = call -> failure;

        assertThatThrownBy(() -> service.completeTaskById("missing", List.of())).isSameAs(failure);
    }

    @Test
    @DisplayName("Non-success assignee response throws IllegalStateException")
    void givenNon2xxOnAssignee_whenSetAssignee_thenIllegalStateException() {
        doReturn(ResponseEntity.status(500).build()).when(api).updateTask(anyString(), any());

        assertThatThrownBy(() -> service.setAssignee("task-1", "x"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unable to update assignee");
    }

    @Test
    @DisplayName("Non-success complete response throws IllegalStateException")
    void givenNon2xxOnComplete_whenComplete_thenIllegalStateException() {
        doReturn(ResponseEntity.status(500).build()).when(api).executeTaskAction(anyString(), any());

        assertThatThrownBy(() -> service.completeTaskById("task-1", List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unable to complete user task");
    }

    @Test
    @DisplayName("Create client uses Flowable decoder on write path")
    void givenWrite_whenCreateClient_thenFlowableDecoderUsed() {
        service.setAssignee("task-1", "kermit");

        assertThat(capturedContext.get().getErrorDecoder()).isInstanceOf(FlowableFeignErrorDecoder.class);
        InOrder order = inOrder(api);
        order.verify(api).updateTask(eq("task-1"), any(FlowableTaskUpdateRequest.class));
    }

    @Test
    @DisplayName("Successful writes complete without throwing")
    void givenOkResponses_whenWrites_thenNoException() {
        assertThatCode(() -> service.setAssignee("task-1", "kermit")).doesNotThrowAnyException();
        assertThatCode(() -> service.completeTaskById("task-1", List.of())).doesNotThrowAnyException();
    }

    private static VariableInstanceData variable(String name, String type, Object value) {
        VariableInstanceData data = new VariableInstanceData();
        data.setName(name);
        data.setType(type);
        data.setValue(value);
        return data;
    }

    private static RuntimeException connectionFailure() {
        return new RuntimeException(new ConnectException("Connection refused"));
    }

    private static RemoteProcessEngineException remoteNotFound() {
        return new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a task with id 'missing'.");
    }

    private record AssigneeCall(String taskId, FlowableTaskUpdateRequest request) {
    }

    private record CompleteCall(String taskId, FlowableTaskActionRequest request) {
    }
}