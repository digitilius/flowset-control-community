/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.processdefinition.impl;

import feign.FeignException;
import feign.RequestInterceptor;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableProcessDefinitionMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessDefinition;
import io.flowset.control.restsupport.flowable.FlowableProcessDefinitionActionRequest;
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
import org.mockito.invocation.InvocationOnMock;
import org.springframework.http.ResponseEntity;

import java.net.ConnectException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FlowableProcessDefinitionServiceImplWriteTest {

    private final FlowableProcessApiClient api = mock(FlowableProcessApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableProcessDefinitionMapper mapper = mock(FlowableProcessDefinitionMapper.class);
    private final RequestInterceptor lockAware = template -> {
    };
    private final AtomicReference<FeignClientCreationContext<?>> capturedContext = new AtomicReference<>();
    private final List<ListCall> listCalls = new ArrayList<>();
    private final List<UpdateCall> updateCalls = new ArrayList<>();
    private final List<DeleteCall> deleteCalls = new ArrayList<>();

    private BpmEngine engine;
    private FlowableProcessDefinitionServiceImpl service;
    private Function<ListCall, FlowableDataResponse<FlowableProcessDefinition>> listResponder;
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

        listCalls.clear();
        updateCalls.clear();
        deleteCalls.clear();
        listResponder = call -> page(List.of(), 0);
        updateResponder = call -> null;
        deleteResponder = call -> null;

        when(api.listProcessDefinitions(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any())).thenAnswer(invocation -> {
            ListCall call = listCall(invocation);
            listCalls.add(call);
            return ResponseEntity.ok(listResponder.apply(call));
        });
        when(api.updateProcessDefinition(anyString(), any())).thenAnswer(invocation -> {
            FlowableProcessDefinitionActionRequest request = invocation.getArgument(1);
            UpdateCall call = new UpdateCall(invocation.getArgument(0), request);
            updateCalls.add(call);
            RuntimeException failure = updateResponder.apply(call);
            if (failure != null) {
                throw failure;
            }
            return ResponseEntity.ok(new FlowableProcessDefinition());
        });
        when(api.deleteDeployment(anyString(), any())).thenAnswer(invocation -> {
            DeleteCall call = new DeleteCall(invocation.getArgument(0), invocation.getArgument(1));
            deleteCalls.add(call);
            RuntimeException failure = deleteResponder.apply(call);
            if (failure != null) {
                throw failure;
            }
            return ResponseEntity.noContent().build();
        });

        service = new FlowableProcessDefinitionServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, mapper);
    }

    @ParameterizedTest
    @ValueSource(strings = {"activate", "suspend"})
    @DisplayName("By-id change suspension state sends PUT with action and include flag and no preflight GET")
    void givenByIdAction_whenChangeState_thenPutPayloadAndNoPreflightGet(String action) {
        boolean include = "activate".equals(action);
        String id = "invoice:1:4";

        changeById(action, id, include);

        assertThat(updateCalls).singleElement().satisfies(call -> {
            assertThat(call.id()).isEqualTo(id);
            assertThat(call.request().getAction()).isEqualTo(action);
            assertThat(call.request().isIncludeProcessInstances()).isEqualTo(include);
        });
        verify(api, never()).getProcessDefinition(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"activate", "suspend"})
    @DisplayName("Decoded target-state conflict is treated as success for by-id writes")
    void givenDecodedTargetStateConflict_whenChangeStateById_thenTreatedAsSuccess(String action) {
        updateResponder = call -> remoteConflict("Process definition with id 'x' " + targetStateText(action));

        assertThatCode(() -> changeById(action, "invoice:1:4", true)).doesNotThrowAnyException();
        assertThat(updateCalls).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"activate", "suspend"})
    @DisplayName("Raw Feign 409 target-state conflict is treated as success for by-id writes")
    void givenRawFeignTargetStateConflict_whenChangeStateById_thenTreatedAsSuccess(String action) {
        updateResponder = call -> feignStatus(409,
                "{\"message\":\"Conflict\",\"exception\":\"Process definition with id 'x' "
                        + targetStateText(action) + "\"}");

        assertThatCode(() -> changeById(action, "invoice:1:4", true)).doesNotThrowAnyException();
        assertThat(updateCalls).hasSize(1);
    }

    @Test
    @DisplayName("Unrelated 409, 404 and remote errors propagate from by-id writes")
    void givenUnrelatedErrors_whenChangeStateById_thenErrorsPropagated() {
        List<RuntimeException> failures = List.of(
                remoteConflict("Process definition has an unrelated conflict"),
                remoteNotFound(),
                remoteBadRequest(),
                feignStatus(409, "{\"message\":\"Conflict\",\"exception\":\"unrelated conflict\"}"),
                feignStatus(404, "{\"message\":\"Not found\",\"exception\":\"Could not find something\"}"));

        for (String action : List.of("activate", "suspend")) {
            for (RuntimeException failure : failures) {
                updateResponder = call -> failure;

                assertThatThrownBy(() -> changeById(action, "invoice:1:4", true)).isSameAs(failure);
            }
        }
        assertThat(updateCalls).hasSize(failures.size() * 2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"activate", "suspend"})
    @DisplayName("By-id connection failure maps to EngineConnectionFailedException with code -1")
    void givenConnectionFailure_whenChangeStateById_thenConnectionExceptionWithCodeMinusOne(String action) {
        updateResponder = call -> connectionFailure();

        assertThatThrownBy(() -> changeById(action, "invoice:1:4", true))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception -> {
                    assertThat(exception.getStatusCode()).isEqualTo(-1);
                    assertThat(exception.getMessage()).contains("Connection refused");
                });
    }

    @Test
    @DisplayName("No selected engine fails all write methods with EngineNotSelectedException")
    void givenNoSelectedEngine_whenWrite_thenEngineNotSelectedException() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThatThrownBy(() -> service.activateById("id", true)).isInstanceOf(EngineNotSelectedException.class);
        assertThatThrownBy(() -> service.suspendById("id", true)).isInstanceOf(EngineNotSelectedException.class);
        assertThatThrownBy(() -> service.activateAllVersionsByKey("key", true))
                .isInstanceOf(EngineNotSelectedException.class);
        assertThatThrownBy(() -> service.suspendAllVersionsByKey("key", true))
                .isInstanceOf(EngineNotSelectedException.class);
        assertThatThrownBy(() -> service.deleteById("id", true)).isInstanceOf(EngineNotSelectedException.class);
        assertThatThrownBy(() -> service.deleteAllVersionsByKey("key", true))
                .isInstanceOf(EngineNotSelectedException.class);
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("By-key activation pages with size 500, key and tenant and skips versions already in target state")
    void givenMultiplePagesAndMixedStates_whenActivateAllVersionsByKey_thenPagesReadAndOnlyNotActiveUpdated() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        List<FlowableProcessDefinition> firstPage = definitions(500);
        firstPage.forEach(definition -> {
            definition.setTenantId("tenant-a");
            definition.setSuspended(false);
        });
        FlowableProcessDefinition alreadyActive = definition("invoice:501:501", "invoice", 501, "Invoice");
        alreadyActive.setTenantId("tenant-a");
        alreadyActive.setSuspended(false);
        FlowableProcessDefinition nullSuspended = definition("invoice:502:502", "invoice", 502, "Invoice");
        nullSuspended.setTenantId("tenant-a");
        nullSuspended.setSuspended(null);
        FlowableProcessDefinition toActivate = definition("invoice:503:503", "invoice", 503, "Invoice");
        toActivate.setTenantId("tenant-a");
        toActivate.setSuspended(true);
        FlowableProcessDefinition otherTenant = definition("invoice:504:504", "invoice", 504, "Invoice");
        otherTenant.setTenantId("tenant-b");
        otherTenant.setSuspended(true);
        listResponder = call -> {
            if (call.start() == 0) {
                return page(firstPage, 504);
            }
            if (call.start() == 500) {
                return page(List.of(alreadyActive, nullSuspended, toActivate, otherTenant), 504);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        service.activateAllVersionsByKey("invoice", true);

        assertThat(listCalls).hasSize(2);
        assertThat(listCalls.get(0)).satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.key()).isEqualTo("invoice");
            assertThat(call.latest()).isNull();
            assertThat(call.tenantId()).isEqualTo("tenant-a");
        });
        assertThat(listCalls.get(1)).satisfies(call -> {
            assertThat(call.start()).isEqualTo(500);
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.key()).isEqualTo("invoice");
            assertThat(call.latest()).isNull();
            assertThat(call.tenantId()).isEqualTo("tenant-a");
        });
        assertThat(updateCalls).singleElement().satisfies(call -> {
            assertThat(call.id()).isEqualTo("invoice:503:503");
            assertThat(call.request().getAction()).isEqualTo("activate");
            assertThat(call.request().isIncludeProcessInstances()).isTrue();
        });
    }

    @Test
    @DisplayName("By-key suspension skips suspended versions, updates active/null versions and forwards include=false")
    void givenMixedStates_whenSuspendAllVersionsByKey_thenOnlyTargetsNotSuspendedUpdated() {
        FlowableProcessDefinition suspended = definition("invoice:1:1", "invoice", 1, "Invoice");
        suspended.setSuspended(true);
        FlowableProcessDefinition active = definition("invoice:2:2", "invoice", 2, "Invoice");
        active.setSuspended(false);
        FlowableProcessDefinition nullSuspended = definition("invoice:3:3", "invoice", 3, "Invoice");
        nullSuspended.setSuspended(null);
        listResponder = call -> page(List.of(suspended, active, nullSuspended), 3);

        service.suspendAllVersionsByKey("invoice", false);

        assertThat(updateCalls).extracting(UpdateCall::id).containsExactly("invoice:2:2", "invoice:3:3");
        assertThat(updateCalls).allSatisfy(call -> {
            assertThat(call.request().getAction()).isEqualTo("suspend");
            assertThat(call.request().isIncludeProcessInstances()).isFalse();
        });
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.key()).isEqualTo("invoice");
            assertThat(call.latest()).isNull();
            assertThat(call.tenantId()).isNull();
        });
    }

    @Test
    @DisplayName("By-key change of empty version list is a no-op")
    void givenNoVersions_whenChangeStateByKey_thenNoUpdates() {
        listResponder = call -> page(List.of(), 0);

        service.activateAllVersionsByKey("missing", true);
        service.suspendAllVersionsByKey("missing", false);

        assertThat(updateCalls).isEmpty();
        assertThat(listCalls).hasSize(2);
        assertThat(listCalls).allSatisfy(call -> {
            assertThat(call.key()).isEqualTo("missing");
            assertThat(call.size()).isEqualTo(500);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"activate", "suspend"})
    @DisplayName("By-key target-state 409 race is treated as success")
    void givenTargetStateConflict_whenChangeStateByKey_thenRaceTreatedAsSuccess(String action) {
        FlowableProcessDefinition definition = definition("invoice:1:1", "invoice", 1, "Invoice");
        definition.setSuspended("activate".equals(action));
        listResponder = call -> page(List.of(definition), 1);
        updateResponder = call -> remoteConflict("Process definition with id 'invoice:1:1' " + targetStateText(action));

        assertThatCode(() -> changeByKey(action, "invoice", true)).doesNotThrowAnyException();
        assertThat(updateCalls).hasSize(1);
    }

    @Test
    @DisplayName("By-key mid-loop failure stops immediately and keeps earlier calls")
    void givenMidLoopFailure_whenChangeStateByKey_thenStopsAndPropagatesWithEarlierCallsPreserved() {
        FlowableProcessDefinition first = definition("invoice:1:1", "invoice", 1, "Invoice");
        first.setSuspended(true);
        FlowableProcessDefinition second = definition("invoice:2:2", "invoice", 2, "Invoice");
        second.setSuspended(true);
        FlowableProcessDefinition third = definition("invoice:3:3", "invoice", 3, "Invoice");
        third.setSuspended(true);
        listResponder = call -> page(List.of(first, second, third), 3);
        RemoteProcessEngineException failure = remoteBadRequest();
        updateResponder = call -> "invoice:2:2".equals(call.id()) ? failure : null;

        assertThatThrownBy(() -> service.activateAllVersionsByKey("invoice", true)).isSameAs(failure);
        assertThat(updateCalls).extracting(UpdateCall::id).containsExactly("invoice:1:1", "invoice:2:2");
    }

    @Test
    @DisplayName("By-key connection failure maps to EngineConnectionFailedException with code -1")
    void givenConnectionFailure_whenChangeStateByKey_thenConnectionExceptionWithCodeMinusOne() {
        listResponder = call -> {
            throw connectionFailure();
        };

        assertThatThrownBy(() -> service.activateAllVersionsByKey("invoice", true))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
        assertThatThrownBy(() -> service.suspendAllVersionsByKey("invoice", false))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Delete by id loads definition then deletes its deployment with cascade")
    void givenExistingDefinition_whenDeleteById_thenGetThenDeleteDeploymentWithCascade(boolean cascade) {
        when(api.getProcessDefinition("invoice:1:4")).thenReturn(ResponseEntity.ok(
                storedDefinition("invoice:1:4", "dep-42", null)));

        service.deleteById("invoice:1:4", cascade);

        InOrder order = inOrder(api);
        order.verify(api).getProcessDefinition("invoice:1:4");
        order.verify(api).deleteDeployment("dep-42", cascade);
        assertThat(deleteCalls).singleElement().satisfies(call -> {
            assertThat(call.deploymentId()).isEqualTo("dep-42");
            assertThat(call.cascade()).isEqualTo(cascade);
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("Delete by id propagates GET 404 without calling DELETE")
    void givenMissingDefinition_whenDeleteById_thenNotFoundPropagatedWithoutDelete(boolean rawFeign) {
        RuntimeException failure = rawFeign
                ? feignStatus(404, "{\"message\":\"Not found\",\"exception\":\"Could not find a process definition with id 'missing'.\"}")
                : remoteNotFound();
        when(api.getProcessDefinition("missing")).thenThrow(failure);

        assertThatThrownBy(() -> service.deleteById("missing", true)).isSameAs(failure);
        verify(api, never()).deleteDeployment(anyString(), any());
    }

    @Test
    @DisplayName("Delete by id hides cross-tenant definition as not found without calling DELETE")
    void givenCrossTenantDefinition_whenDeleteById_thenNotFoundWithoutDelete() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        when(api.getProcessDefinition("invoice:1:4")).thenReturn(ResponseEntity.ok(
                storedDefinition("invoice:1:4", "dep-42", "tenant-b")));

        assertThatThrownBy(() -> service.deleteById("invoice:1:4", true))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Not found");
                    assertThat(exception.getResponseMessage()).contains("Could not find")
                            .contains("invoice:1:4");
                });
        verify(api, never()).deleteDeployment(anyString(), any());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("Delete by id fails without DELETE when deployment id is blank")
    void givenBlankDeploymentId_whenDeleteById_thenFailsWithoutDelete(String deploymentId) {
        when(api.getProcessDefinition("invoice:1:4")).thenReturn(ResponseEntity.ok(
                storedDefinition("invoice:1:4", deploymentId, null)));

        assertThatThrownBy(() -> service.deleteById("invoice:1:4", true))
                .isInstanceOf(IllegalStateException.class);
        verify(api, never()).deleteDeployment(anyString(), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("Delete by id propagates DELETE errors")
    void givenDeleteFailure_whenDeleteById_thenFailurePropagated(boolean rawFeign) {
        when(api.getProcessDefinition("invoice:1:4")).thenReturn(ResponseEntity.ok(
                storedDefinition("invoice:1:4", "dep-42", null)));
        RuntimeException failure = rawFeign
                ? feignStatus(404, "{\"message\":\"Not found\",\"exception\":\"Could not find a deployment with id 'dep-42'.\"}")
                : remoteBadRequest();
        deleteResponder = call -> failure;

        assertThatThrownBy(() -> service.deleteById("invoice:1:4", true)).isSameAs(failure);
    }

    @Test
    @DisplayName("Delete by id connection failure maps to EngineConnectionFailedException with code -1")
    void givenConnectionFailure_whenDeleteById_thenConnectionExceptionWithCodeMinusOne() {
        when(api.getProcessDefinition("invoice:1:4")).thenReturn(ResponseEntity.ok(
                storedDefinition("invoice:1:4", "dep-42", null)));
        deleteResponder = call -> connectionFailure();

        assertThatThrownBy(() -> service.deleteById("invoice:1:4", true))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Delete by key pages with size 500/key/tenant, filters tenant, deduplicates deployments and forwards cascade")
    void givenSharedDeploymentsAcrossPages_whenDeleteAllVersionsByKey_thenTenantFilteredDedupedAndDeletedOnce(
            boolean cascade) {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        List<FlowableProcessDefinition> firstPage = definitions(500);
        firstPage.forEach(definition -> {
            definition.setTenantId("tenant-a");
            definition.setDeploymentId("dep-1");
        });
        FlowableProcessDefinition secondDeployment = storedDefinition("invoice:501:501", "dep-2", "tenant-a");
        FlowableProcessDefinition duplicateDeployment = storedDefinition("invoice:502:502", "dep-1", "tenant-a");
        FlowableProcessDefinition otherTenant = storedDefinition("invoice:503:503", "dep-other", "tenant-b");
        FlowableProcessDefinition noDeployment = definition("invoice:504:504", "invoice", 504, "Invoice");
        noDeployment.setTenantId("tenant-a");
        noDeployment.setDeploymentId(null);
        listResponder = call -> {
            if (call.start() == 0) {
                return page(firstPage, 504);
            }
            if (call.start() == 500) {
                return page(List.of(secondDeployment, duplicateDeployment, otherTenant, noDeployment), 504);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        service.deleteAllVersionsByKey("invoice", cascade);

        assertThat(listCalls).hasSize(2);
        assertThat(listCalls.get(0)).satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.key()).isEqualTo("invoice");
            assertThat(call.latest()).isNull();
            assertThat(call.tenantId()).isEqualTo("tenant-a");
        });
        assertThat(listCalls.get(1)).satisfies(call -> {
            assertThat(call.start()).isEqualTo(500);
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.key()).isEqualTo("invoice");
            assertThat(call.latest()).isNull();
            assertThat(call.tenantId()).isEqualTo("tenant-a");
        });
        assertThat(deleteCalls).extracting(DeleteCall::deploymentId).containsExactly("dep-1", "dep-2");
        assertThat(deleteCalls).allSatisfy(call -> assertThat(call.cascade()).isEqualTo(cascade));
    }

    @Test
    @DisplayName("Delete by key with empty version list is a no-op")
    void givenNoDefinitions_whenDeleteAllVersionsByKey_thenNoDeletes() {
        listResponder = call -> page(List.of(), 0);

        service.deleteAllVersionsByKey("missing", true);

        assertThat(deleteCalls).isEmpty();
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.key()).isEqualTo("missing");
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.latest()).isNull();
        });
    }

    @Test
    @DisplayName("Delete by key treats DELETE 404 as already deleted and continues with remaining deployments")
    void givenNotFoundDeletes_whenDeleteAllVersionsByKey_thenContinuesWithRemainingDeployments() {
        List<FlowableProcessDefinition> definitions = List.of(
                storedDefinition("invoice:1:1", "dep-1", null),
                storedDefinition("invoice:2:2", "dep-2", null),
                storedDefinition("invoice:3:3", "dep-3", null));
        listResponder = call -> page(definitions, 3);
        RemoteProcessEngineException decodedNotFound = remoteNotFound();
        FeignException rawNotFound = feignStatus(404,
                "{\"message\":\"Not found\",\"exception\":\"Could not find a deployment with id 'dep-2'.\"}");
        deleteResponder = call -> switch (call.deploymentId()) {
            case "dep-1" -> decodedNotFound;
            case "dep-2" -> rawNotFound;
            default -> null;
        };

        assertThatCode(() -> service.deleteAllVersionsByKey("invoice", false)).doesNotThrowAnyException();
        assertThat(deleteCalls).extracting(DeleteCall::deploymentId).containsExactly("dep-1", "dep-2", "dep-3");
    }

    @Test
    @DisplayName("Delete by key stops and propagates a non-404 failure")
    void givenNonNotFoundDeleteFailure_whenDeleteAllVersionsByKey_thenStopsAndPropagates() {
        List<FlowableProcessDefinition> definitions = List.of(
                storedDefinition("invoice:1:1", "dep-1", null),
                storedDefinition("invoice:2:2", "dep-2", null),
                storedDefinition("invoice:3:3", "dep-3", null));
        listResponder = call -> page(definitions, 3);
        RemoteProcessEngineException failure = remoteBadRequest();
        deleteResponder = call -> "dep-2".equals(call.deploymentId()) ? failure : null;

        assertThatThrownBy(() -> service.deleteAllVersionsByKey("invoice", true)).isSameAs(failure);
        assertThat(deleteCalls).extracting(DeleteCall::deploymentId).containsExactly("dep-1", "dep-2");
    }

    @Test
    @DisplayName("Delete by key connection failure maps to EngineConnectionFailedException with code -1")
    void givenDeleteConnectionFailure_whenDeleteAllVersionsByKey_thenConnectionExceptionWithCodeMinusOne() {
        listResponder = call -> page(List.of(storedDefinition("invoice:1:1", "dep-1", null)), 1);
        deleteResponder = call -> connectionFailure();

        assertThatThrownBy(() -> service.deleteAllVersionsByKey("invoice", true))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    private void changeById(String action, String id, boolean includeInstances) {
        if ("activate".equals(action)) {
            service.activateById(id, includeInstances);
        } else if ("suspend".equals(action)) {
            service.suspendById(id, includeInstances);
        } else {
            throw new IllegalArgumentException("Unknown action " + action);
        }
    }

    private void changeByKey(String action, String key, boolean includeInstances) {
        if ("activate".equals(action)) {
            service.activateAllVersionsByKey(key, includeInstances);
        } else if ("suspend".equals(action)) {
            service.suspendAllVersionsByKey(key, includeInstances);
        } else {
            throw new IllegalArgumentException("Unknown action " + action);
        }
    }

    private static String targetStateText(String action) {
        return "activate".equals(action) ? "is already active" : "is already suspended";
    }

    private static RuntimeException connectionFailure() {
        return new RuntimeException(new ConnectException("Connection refused"));
    }

    private static RemoteProcessEngineException remoteConflict(String responseMessage) {
        return new RemoteProcessEngineException("Conflict")
                .withEngineExceptionType("Conflict")
                .withResponseMessage(responseMessage);
    }

    private static RemoteProcessEngineException remoteNotFound() {
        return new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a process definition with id 'missing'.");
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

    private static FlowableDataResponse<FlowableProcessDefinition> page(
            List<FlowableProcessDefinition> definitions,
            long total) {
        FlowableDataResponse<FlowableProcessDefinition> response = new FlowableDataResponse<>();
        response.setData(definitions);
        response.setTotal(total);
        response.setSize(definitions.size());
        return response;
    }

    private static List<FlowableProcessDefinition> definitions(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> definition("id-" + index, "invoice", index + 1, "Invoice"))
                .toList();
    }

    private static FlowableProcessDefinition definition(String id, String key, int version, String name) {
        FlowableProcessDefinition definition = new FlowableProcessDefinition();
        definition.setId(id);
        definition.setKey(key);
        definition.setVersion(version);
        definition.setName(name);
        definition.setSuspended(false);
        return definition;
    }

    private static FlowableProcessDefinition storedDefinition(String id, String deploymentId, String tenantId) {
        FlowableProcessDefinition definition = definition(id, "invoice", 1, "Invoice");
        definition.setDeploymentId(deploymentId);
        definition.setTenantId(tenantId);
        return definition;
    }

    private static ListCall listCall(InvocationOnMock invocation) {
        return new ListCall(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2),
                invocation.getArgument(3), invocation.getArgument(4), invocation.getArgument(5),
                invocation.getArgument(6), invocation.getArgument(7), invocation.getArgument(8),
                invocation.getArgument(9), invocation.getArgument(10), invocation.getArgument(11));
    }

    private record ListCall(Integer start, Integer size, String sort, String order, String key, String keyLike,
                            String nameLike, Integer version, String deploymentId, Boolean suspended, Boolean latest,
                            String tenantId) {
    }

    private record UpdateCall(String id, FlowableProcessDefinitionActionRequest request) {
    }

    private record DeleteCall(String deploymentId, Boolean cascade) {
    }
}
