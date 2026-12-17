/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.processinstance.impl;

import feign.FeignException;
import feign.RequestInterceptor;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.processinstance.ProcessInstanceData;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableProcessInstanceMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableProcessInstanceActionRequest;
import io.flowset.control.restsupport.flowable.FlowableProcessInstanceCreateRequest;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.processinstance.ProcessInstanceBulkTerminateContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FlowableProcessInstanceServiceImplWriteTest {

    private final FlowableProcessApiClient api = mock(FlowableProcessApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableProcessInstanceMapper mapper = mock(FlowableProcessInstanceMapper.class);
    private final RequestInterceptor lockAware = template -> {
    };
    private final AtomicReference<FeignClientCreationContext<?>> capturedContext = new AtomicReference<>();
    private final List<CreateCall> createCalls = new ArrayList<>();
    private final List<UpdateCall> updateCalls = new ArrayList<>();
    private final List<DeleteCall> deleteCalls = new ArrayList<>();

    private BpmEngine engine;
    private FlowableProcessInstanceServiceImpl service;
    private Function<CreateCall, RuntimeException> createResponder;
    private Function<UpdateCall, RuntimeException> updateResponder;
    private Function<DeleteCall, RuntimeException> deleteResponder;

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

        createCalls.clear();
        updateCalls.clear();
        deleteCalls.clear();
        createResponder = call -> null;
        updateResponder = call -> null;
        deleteResponder = call -> null;

        when(api.createProcessInstance(any())).thenAnswer(invocation -> {
            FlowableProcessInstanceCreateRequest request = invocation.getArgument(0);
            CreateCall call = new CreateCall(request);
            createCalls.add(call);
            RuntimeException failure = createResponder.apply(call);
            if (failure != null) {
                throw failure;
            }
            FlowableProcessInstance body = startedInstance("pi-new", request);
            return ResponseEntity.status(201).body(body);
        });
        when(api.updateProcessInstance(anyString(), any())).thenAnswer(invocation -> {
            UpdateCall call = new UpdateCall(invocation.getArgument(0), invocation.getArgument(1));
            updateCalls.add(call);
            RuntimeException failure = updateResponder.apply(call);
            if (failure != null) {
                throw failure;
            }
            return ResponseEntity.ok(new FlowableProcessInstance());
        });
        when(api.deleteProcessInstance(anyString(), any())).thenAnswer(invocation -> {
            DeleteCall call = new DeleteCall(invocation.getArgument(0), invocation.getArgument(1));
            deleteCalls.add(call);
            RuntimeException failure = deleteResponder.apply(call);
            if (failure != null) {
                throw failure;
            }
            return ResponseEntity.noContent().build();
        });

        when(mapper.toProcessInstanceData(any(FlowableProcessInstance.class))).thenAnswer(invocation -> {
            FlowableProcessInstance source = invocation.getArgument(0);
            ProcessInstanceData data = new ProcessInstanceData();
            data.setId(source.getId());
            data.setInstanceId(source.getId());
            data.setBusinessKey(source.getBusinessKey());
            data.setProcessDefinitionId(source.getProcessDefinitionId());
            return data;
        });

        service = new FlowableProcessInstanceServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, mapper);
    }

    @Test
    @DisplayName("Start by definition id sends POST without tenantId and maps the created instance")
    void givenDefinitionIdVariablesAndBusinessKey_whenStart_thenCreateRequestSentAndMapped() throws Exception {
        VariableInstanceData amount = variable("amount", "integer", 42);
        Date startedAt = new Date();
        VariableInstanceData started = variable("started", "date", startedAt);
        VariableInstanceData label = variable("label", "string", "Test");

        ProcessInstanceData result = service.startProcessByDefinitionId(
                "invoice:3:abc", List.of(amount, started, label), "BK-9");

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("pi-new");
        assertThat(createCalls).singleElement().satisfies(call -> {
            FlowableProcessInstanceCreateRequest request = call.request();
            assertThat(request.getProcessDefinitionId()).isEqualTo("invoice:3:abc");
            assertThat(request.getBusinessKey()).isEqualTo("BK-9");
            assertThat(request.getVariables()).hasSize(3);
            JsonMapper json = new JsonMapper();
            String jsonBody = json.writeValueAsString(request);
            assertThat(jsonBody).doesNotContain("tenantId");
        });
        verify(mapper).toProcessInstanceData(any(FlowableProcessInstance.class));
    }

    @Test
    @DisplayName("Start omits business key and variables when empty")
    void givenNoBusinessKeyOrVariables_whenStart_thenOptionalFieldsOmitted() {
        service.startProcessByDefinitionId("invoice:1:abc", List.of(), null);

        assertThat(createCalls).singleElement().satisfies(call -> {
            FlowableProcessInstanceCreateRequest request = call.request();
            assertThat(request.getBusinessKey()).isNull();
            assertThat(request.getVariables()).isNull();
        });
    }

    @Test
    @DisplayName("Binary variable on start fails fast before HTTP")
    void givenBinaryVariable_whenStart_thenIllegalArgumentExceptionAndNoHttp() {
        VariableInstanceData binary = variable("payload", "binary", new byte[] {1});

        assertThatThrownBy(() -> service.startProcessByDefinitionId("invoice:1:abc", List.of(binary), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("binary");
        verify(api, never()).createProcessInstance(any());
    }

    @Test
    @DisplayName("No selected engine returns null for start without HTTP")
    void givenNoSelectedEngine_whenStart_thenNullAndNoHttp() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThat(service.startProcessByDefinitionId("invoice:1:abc", List.of(), "BK")).isNull();
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Connection error on start maps to EngineConnectionFailedException with code -1")
    void givenConnectionFailure_whenStart_thenConnectionException() {
        createResponder = call -> connectionFailure();

        assertThatThrownBy(() -> service.startProcessByDefinitionId("invoice:1:abc", List.of(), null))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"suspend", "activate"})
    @DisplayName("By-id state change sends PUT with action only")
    void givenAction_whenChangeStateById_thenPutPayload(String action) {
        changeById(action, "pi-1");

        assertThat(updateCalls).singleElement().satisfies(call -> {
            assertThat(call.id()).isEqualTo("pi-1");
            assertThat(call.request().getAction()).isEqualTo(action);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"suspend", "activate"})
    @DisplayName("Decoded target-state conflict is treated as success for by-id writes")
    void givenDecodedTargetStateConflict_whenChangeStateById_thenTreatedAsSuccess(String action) {
        updateResponder = call -> instanceConflict("Process instance with id 'pi-1' " + targetStateText(action));

        assertThatCode(() -> changeById(action, "pi-1")).doesNotThrowAnyException();
        assertThat(updateCalls).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"suspend", "activate"})
    @DisplayName("Raw Feign 409 target-state conflict is treated as success for by-id writes")
    void givenRawFeignTargetStateConflict_whenChangeStateById_thenTreatedAsSuccess(String action) {
        updateResponder = call -> feignStatus(409,
                "{\"message\":\"Conflict\",\"exception\":\"Process instance with id 'pi-1' "
                        + targetStateText(action) + "\"}");

        assertThatCode(() -> changeById(action, "pi-1")).doesNotThrowAnyException();
        assertThat(updateCalls).hasSize(1);
    }

    @Test
    @DisplayName("Terminate by id sends DELETE without delete reason")
    void givenProcessInstanceId_whenTerminateById_thenDeleteWithoutReason() {
        service.terminateById("pi-1");

        assertThat(deleteCalls).singleElement().satisfies(call -> {
            assertThat(call.id()).isEqualTo("pi-1");
            assertThat(call.deleteReason()).isNull();
        });
    }

    @Test
    @DisplayName("Bulk terminate loops ids, forwards delete reason and skips 404")
    void givenIdsReasonAndMissing_whenBulkTerminate_thenDeletesInOrderAndSkipsNotFound() {
        deleteResponder = call -> "missing".equals(call.id()) ? remoteNotFound() : null;

        ProcessInstanceBulkTerminateContext context = new ProcessInstanceBulkTerminateContext(List.of("pi-1", "missing", "pi-2"))
                .setReason("Cleanup")
                .setSkipCustomListeners(true)
                .setSkipSubprocesses(true)
                .setSkipIoMappings(true);

        assertThat(service.terminateByIdsAsync(context)).isNull();
        assertThat(deleteCalls).extracting(DeleteCall::id).containsExactly("pi-1", "missing", "pi-2");
        assertThat(deleteCalls).allSatisfy(call -> assertThat(call.deleteReason()).isEqualTo("Cleanup"));
    }

    @Test
    @DisplayName("Bulk terminate propagates non-not-found errors")
    void givenErrorOnBulkTerminate_whenNotNotFound_thenPropagates() {
        RemoteProcessEngineException failure = remoteBadRequest();
        deleteResponder = call -> failure;

        ProcessInstanceBulkTerminateContext context =
                new ProcessInstanceBulkTerminateContext(List.of("pi-1")).setReason("x");

        assertThatThrownBy(() -> service.terminateByIdsAsync(context)).isSameAs(failure);
    }

    @ParameterizedTest
    @ValueSource(strings = {"suspend", "activate"})
    @DisplayName("Bulk state change loops ids synchronously and returns null batch")
    void givenIds_whenBulkChangeState_thenLoopsAndReturnsNull(String action) {
        updateResponder = call -> "pi-2".equals(call.id())
                ? instanceConflict("Process instance with id 'pi-2' " + targetStateText(action))
                : null;

        assertThat(bulkChange(action, List.of("pi-1", "pi-2", " "))).isNull();
        assertThat(updateCalls).extracting(UpdateCall::id).containsExactly("pi-1", "pi-2");
        assertThat(updateCalls).allSatisfy(call -> assertThat(call.request().getAction()).isEqualTo(action));
    }

    @Test
    @DisplayName("No selected engine returns null for bulk operations without HTTP")
    void givenNoSelectedEngine_whenBulkWrites_thenNullAndNoHttp() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThat(service.terminateByIdsAsync(new ProcessInstanceBulkTerminateContext(List.of("pi-1")))).isNull();
        assertThat(service.activateByIdsAsync(List.of("pi-1"))).isNull();
        assertThat(service.suspendByIdsAsync(List.of("pi-1"))).isNull();
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("No selected engine single suspend/activate/terminate complete without throwing")
    void givenNoSelectedEngine_whenSingleWrites_thenNoThrowAndNoHttp() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThatCode(() -> service.suspendById("pi-1")).doesNotThrowAnyException();
        assertThatCode(() -> service.activateById("pi-1")).doesNotThrowAnyException();
        assertThatCode(() -> service.terminateById("pi-1")).doesNotThrowAnyException();
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Connection error on bulk suspend maps to EngineConnectionFailedException")
    void givenConnectionFailure_whenBulkSuspend_thenConnectionException() {
        updateResponder = call -> connectionFailure();

        assertThatThrownBy(() -> service.suspendByIdsAsync(List.of("pi-1")))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    @Test
    @DisplayName("Create client uses Flowable decoder on write path")
    void givenWrite_whenCreateClient_thenFlowableDecoderUsed() {
        service.suspendById("pi-1");

        assertThat(capturedContext.get().getErrorDecoder()).isInstanceOf(FlowableFeignErrorDecoder.class);
        InOrder order = inOrder(api);
        order.verify(api).updateProcessInstance(eq("pi-1"), any(FlowableProcessInstanceActionRequest.class));
    }

    private void changeById(String action, String id) {
        if ("activate".equals(action)) {
            service.activateById(id);
        } else if ("suspend".equals(action)) {
            service.suspendById(id);
        } else {
            throw new IllegalArgumentException("Unknown action " + action);
        }
    }

    private Object bulkChange(String action, List<String> ids) {
        if ("activate".equals(action)) {
            return service.activateByIdsAsync(ids);
        }
        if ("suspend".equals(action)) {
            return service.suspendByIdsAsync(ids);
        }
        throw new IllegalArgumentException("Unknown action " + action);
    }

    private static String targetStateText(String action) {
        return "activate".equals(action) ? "is already active" : "is already suspended";
    }

    private static VariableInstanceData variable(String name, String type, Object value) {
        VariableInstanceData data = new VariableInstanceData();
        data.setName(name);
        data.setType(type);
        data.setValue(value);
        return data;
    }

    private static FlowableProcessInstance startedInstance(String id, FlowableProcessInstanceCreateRequest request) {
        FlowableProcessInstance instance = new FlowableProcessInstance();
        instance.setId(id);
        instance.setBusinessKey(request.getBusinessKey());
        instance.setProcessDefinitionId(request.getProcessDefinitionId());
        instance.setSuspended(false);
        return instance;
    }

    private static RuntimeException connectionFailure() {
        return new RuntimeException(new ConnectException("Connection refused"));
    }

    private static RemoteProcessEngineException instanceConflict(String responseMessage) {
        return new RemoteProcessEngineException("Conflict")
                .withEngineExceptionType("Conflict")
                .withResponseMessage(responseMessage);
    }

    private static RemoteProcessEngineException remoteNotFound() {
        return new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a process instance with id 'missing'.");
    }

    private static RemoteProcessEngineException remoteBadRequest() {
        return new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad request")
                .withResponseMessage("Invalid request");
    }

    private static FeignException feignStatus(int status, String body) {
        FeignException exception = mock(FeignException.class);
        when(exception.status()).thenReturn(status);
        when(exception.contentUTF8()).thenReturn(body);
        return exception;
    }

    private record CreateCall(FlowableProcessInstanceCreateRequest request) {
    }

    private record UpdateCall(String id, FlowableProcessInstanceActionRequest request) {
    }

    private record DeleteCall(String id, String deleteReason) {
    }
}