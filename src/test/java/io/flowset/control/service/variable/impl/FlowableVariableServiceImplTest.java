/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.variable.impl;

import feign.RequestInterceptor;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.VariableFilter;
import io.flowset.control.entity.variable.HistoricVariableInstanceData;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableVariableMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableExecution;
import io.flowset.control.restsupport.flowable.FlowableExecutionQueryRequest;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableHistoricActivityInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableRestVariable;
import io.flowset.control.restsupport.flowable.FlowableVariableInstanceResponse;
import io.flowset.control.restsupport.flowable.FlowableVariableQueryRequest;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.variable.FlowableVariableIdCodec;
import io.flowset.control.service.variable.VariableLoadContext;
import io.jmix.core.Sort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;

import java.net.ConnectException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FlowableVariableServiceImplTest {

    private final FlowableProcessApiClient api = mock(FlowableProcessApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableVariableMapper mapper = mock(FlowableVariableMapper.class);
    private final RequestInterceptor lockAware = template -> {
    };
    private final AtomicReference<FeignClientCreationContext<?>> capturedContext = new AtomicReference<>();
    private final List<VariableQueryCall> queryCalls = new ArrayList<>();
    private final List<VariableQueryCall> historicQueryCalls = new ArrayList<>();
    private final List<ExecutionQueryCall> executionQueryCalls = new ArrayList<>();
    private final AtomicReference<Map<String, String>> activityRequestBody = new AtomicReference<>();
    private final AtomicReference<Integer> activityStart = new AtomicReference<>();
    private final AtomicReference<Integer> activitySize = new AtomicReference<>();

    private BpmEngine engine;
    private FlowableVariableServiceImpl service;
    private Function<VariableQueryCall, FlowableDataResponse<FlowableVariableInstanceResponse>> queryResponder;
    private Function<VariableQueryCall, FlowableDataResponse<FlowableVariableInstanceResponse>> historicQueryResponder;
    private Function<String, List<FlowableExecution>> executionResponder;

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
        when(mapper.toVariableInstanceData(any())).thenAnswer(invocation -> {
            FlowableVariableInstanceResponse source = invocation.getArgument(0);
            if (source == null) {
                return null;
            }
            VariableInstanceData target = new VariableInstanceData();
            target.setId(source.getId());
            target.setVariableInstanceId(source.getId());
            target.setName(source.getVariable() != null ? source.getVariable().getName() : null);
            target.setExecutionId(source.getExecutionId());
            return target;
        });
        when(mapper.toHistoricVariableInstanceData(any())).thenAnswer(invocation -> {
            FlowableVariableInstanceResponse source = invocation.getArgument(0);
            if (source == null) {
                return null;
            }
            HistoricVariableInstanceData target = new HistoricVariableInstanceData();
            target.setId(source.getId());
            target.setHistoricVariableInstanceId(source.getId());
            target.setName(source.getVariable() != null ? source.getVariable().getName() : null);
            target.setProcessInstanceId(source.getProcessInstanceId());
            target.setTaskId(source.getTaskId());
            target.setExecutionId(source.getExecutionId());
            return target;
        });

        queryCalls.clear();
        historicQueryCalls.clear();
        executionQueryCalls.clear();
        queryResponder = call -> variablePage(List.of(), 0);
        historicQueryResponder = call -> variablePage(List.of(), 0);
        executionResponder = parentId -> List.of();
        when(api.queryExecutions(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            FlowableExecutionQueryRequest request = invocation.getArgument(0);
            executionQueryCalls.add(new ExecutionQueryCall(request.getParentId(),
                    invocation.getArgument(1), invocation.getArgument(2)));
            return ResponseEntity.ok(executionPage(executionResponder.apply(request.getParentId())));
        });
        when(api.queryVariableInstances(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            VariableQueryCall call = variableQueryCall(invocation);
            queryCalls.add(call);
            return ResponseEntity.ok(queryResponder.apply(call));
        });
        when(api.queryHistoricVariableInstances(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            VariableQueryCall call = variableQueryCall(invocation);
            historicQueryCalls.add(call);
            return ResponseEntity.ok(historicQueryResponder.apply(call));
        });
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenReturn(ResponseEntity.ok(activityPage(List.of())));

        service = new FlowableVariableServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, mapper);
    }

    @Test
    @DisplayName("Selected engine client uses Flowable decoder and lock-aware authentication")
    void givenSelectedEngine_whenCreateClient_thenFlowableDecoderAndLockAwareAuthUsed() {
        assertThat(service.getRuntimeVariablesCount(null)).isZero();

        assertThat(capturedContext.get().getClientClass()).isEqualTo(FlowableProcessApiClient.class);
        assertThat(capturedContext.get().getUrl()).isEqualTo("http://localhost:8080/process-api");
        assertThat(capturedContext.get().getErrorDecoder()).isInstanceOf(FlowableFeignErrorDecoder.class);
        assertThat(capturedContext.get().getRequestInterceptor()).isSameAs(lockAware);
        assertThat(capturedContext.get().getConnectTimeout()).isNull();
        assertThat(capturedContext.get().getReadTimeout()).isNull();
    }

    @Test
    @DisplayName("No filter loads a page with explicit paging, no sort, no filters and no tenant")
    void givenNoFilterAndNoTenant_whenFindRuntimeVariables_thenPageRequestedAndRowsMapped() {
        queryResponder = call -> variablePage(List.of(variable("var-1", "pi-1", null, "exec-1", "amount")), 1);

        List<VariableInstanceData> result = service.findRuntimeVariables(new VariableLoadContext()
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).extracting(VariableInstanceData::getId).containsExactly("var-1");
        assertThat(queryCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(10);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
            FlowableVariableQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isNull();
            assertThat(request.getExecutionId()).isNull();
            assertThat(request.getTaskId()).isNull();
            assertThat(request.getVariableName()).isNull();
            assertThat(request.getVariableNameLike()).isNull();
            assertThat(request.getExcludeTaskVariables()).isNull();
            assertThat(request.getExcludeLocalVariables()).isNull();
        });
    }

    @Test
    @DisplayName("Direct filters are sent as query body and blank values are omitted")
    void givenSupportedAndBlankFilters_whenFindRuntimeVariablesAndCount_thenRequestPopulated() {
        VariableFilter filter = new VariableFilter();
        filter.setProcessInstanceId("pi-1");
        filter.setExecutionId("exec-1");
        filter.setVariableName("amount");
        queryResponder = call -> variablePage(List.of(variable("var-1", "pi-1", null, "exec-1", "amount")), 1);

        List<VariableInstanceData> result = service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getRuntimeVariablesCount(filter);

        assertThat(result).hasSize(1);
        assertThat(count).isEqualTo(1);
        assertThat(queryCalls).hasSize(2);
        assertThat(queryCalls).allSatisfy(call -> {
            FlowableVariableQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(request.getExecutionId()).isEqualTo("exec-1");
            assertThat(request.getVariableName()).isEqualTo("amount");
            assertThat(request.getVariableNameLike()).isNull();
            assertThat(request.getExcludeTaskVariables()).isNull();
            assertThat(request.getExcludeLocalVariables()).isNull();
        });

        queryCalls.clear();
        VariableFilter blank = new VariableFilter();
        blank.setProcessInstanceId(" ");
        blank.setExecutionId("");
        blank.setVariableScopeId("  ");
        blank.setVariableName(" ");
        blank.setActivityInstanceId("");
        service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(blank)
                .setFirstResult(0)
                .setMaxResults(1));
        assertThat(queryCalls).singleElement().satisfies(call -> {
            FlowableVariableQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isNull();
            assertThat(request.getExecutionId()).isNull();
            assertThat(request.getVariableName()).isNull();
            assertThat(request.getTaskId()).isNull();
        });
    }

    @Test
    @DisplayName("variableScopeId wins over executionId and activityInstanceId; executionId wins over activityInstanceId")
    void givenScopePrecedence_whenFindRuntimeVariables_thenHighestPrecedenceScopeSentWithoutActivityLookup() {
        VariableFilter scopeWins = new VariableFilter();
        scopeWins.setVariableScopeId("scope-exec");
        scopeWins.setExecutionId("exec-1");
        scopeWins.setActivityInstanceId("act-1");
        service.findRuntimeVariables(new VariableLoadContext().setFilter(scopeWins)
                .setFirstResult(0).setMaxResults(1));

        VariableFilter executionWins = new VariableFilter();
        executionWins.setExecutionId("exec-2");
        executionWins.setActivityInstanceId("act-2");
        service.findRuntimeVariables(new VariableLoadContext().setFilter(executionWins)
                .setFirstResult(0).setMaxResults(1));

        assertThat(queryCalls).hasSize(2);
        assertThat(queryCalls.get(0).request().getExecutionId()).isEqualTo("scope-exec");
        assertThat(queryCalls.get(1).request().getExecutionId()).isEqualTo("exec-2");
        verify(api, never()).queryHistoricActivityInstances(any(), any(), any());
    }

    @Test
    @DisplayName("activityInstanceId resolves executionId through historic activity query and combines with processInstanceId")
    void givenActivityInstance_whenFindRuntimeVariablesAndCount_thenExecutionResolvedAndSent() {
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenAnswer(invocation -> {
            activityRequestBody.set(invocation.getArgument(0));
            activityStart.set(invocation.getArgument(1));
            activitySize.set(invocation.getArgument(2));
            return ResponseEntity.ok(activityPage(List.of(activity("act-1", "task-9", "exec-7"))));
        });
        VariableFilter filter = new VariableFilter();
        filter.setActivityInstanceId("act-1");
        filter.setProcessInstanceId("pi-1");
        queryResponder = call -> variablePage(List.of(variable("var-1", "pi-1", null, "exec-7", "amount")), 1);

        List<VariableInstanceData> result = service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getRuntimeVariablesCount(filter);

        assertThat(result).hasSize(1);
        assertThat(count).isEqualTo(1);
        assertThat(activityRequestBody.get()).containsEntry("activityInstanceId", "act-1")
                .containsEntry("processInstanceId", "pi-1");
        assertThat(activityStart.get()).isZero();
        assertThat(activitySize.get()).isEqualTo(1);
        assertThat(queryCalls).hasSize(2).allSatisfy(call -> {
            assertThat(call.request().getExecutionId()).isEqualTo("exec-7");
            assertThat(call.request().getProcessInstanceId()).isEqualTo("pi-1");
        });
        verify(api, times(2)).queryHistoricActivityInstances(any(), any(), any());
    }

    @Test
    @DisplayName("Plain activity keeps a single execution variable query after checking child executions")
    void givenPlainActivity_whenFindRuntimeVariablesAndCount_thenSingleExecutionQueried() {
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenReturn(ResponseEntity.ok(
                activityPage(List.of(activity("act-plain", null, "exec-1", "userTask")))));
        VariableFilter filter = new VariableFilter();
        filter.setActivityInstanceId("act-plain");
        queryResponder = call -> variablePage(
                List.of(variable("var-1", "pi-1", null, "exec-1", "amount")), 1);

        List<VariableInstanceData> result = service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getRuntimeVariablesCount(filter);

        assertThat(result).extracting(VariableInstanceData::getId).containsExactly("var-1");
        assertThat(count).isEqualTo(1);
        assertThat(queryCalls).hasSize(2).allSatisfy(call ->
                assertThat(call.request().getExecutionId()).isEqualTo("exec-1"));
        assertThat(executionQueryCalls).extracting(ExecutionQueryCall::parentId)
                .containsOnly("exec-1");
    }

    @Test
    @DisplayName("Subprocess scope merges and deduplicates variables from scope and child executions")
    void givenSubprocessActivity_whenFindRuntimeVariablesAndCount_thenScopeAndChildrenMergedAndDeduplicated() {
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenReturn(ResponseEntity.ok(
                activityPage(List.of(activity("act-sub", null, "exec-scope", "subProcess")))));
        executionResponder = parentId -> switch (parentId) {
            case "exec-scope" -> List.of(
                    execution("exec-child-1", "exec-scope"),
                    execution("exec-child-2", "exec-scope"));
            default -> List.of();
        };
        VariableFilter filter = new VariableFilter();
        filter.setActivityInstanceId("act-sub");
        filter.setProcessInstanceId("pi-1");
        filter.setVariableName("amount");
        queryResponder = call -> switch (call.request().getExecutionId()) {
            case "exec-scope" -> variablePage(List.of(
                    variable("var-1", "pi-1", null, "exec-scope", "amount"),
                    variable("var-2", "pi-1", null, "exec-scope", "amount")), 2);
            case "exec-child-1" -> variablePage(List.of(
                    variable("var-2", "pi-1", null, "exec-child-1", "amount"),
                    variable("var-3", "pi-1", null, "exec-child-1", "amount")), 2);
            case "exec-child-2" -> variablePage(List.of(
                    variable("var-4", "pi-1", null, "exec-child-2", "amount")), 1);
            default -> variablePage(List.of(), 0);
        };

        List<VariableInstanceData> result = service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getRuntimeVariablesCount(filter);

        assertThat(result).extracting(VariableInstanceData::getId)
                .containsExactly("var-1", "var-2", "var-3", "var-4");
        assertThat(count).isEqualTo(4);
        assertThat(queryCalls).hasSize(6).allSatisfy(call -> {
            assertThat(call.request().getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(call.request().getVariableName()).isEqualTo("amount");
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
        });
        assertThat(queryCalls.stream().map(call -> call.request().getExecutionId()).distinct().toList())
                .containsExactly("exec-scope", "exec-child-1", "exec-child-2");
        assertThat(executionQueryCalls.subList(0, 3)).extracting(ExecutionQueryCall::parentId)
                .containsExactly("exec-scope", "exec-child-1", "exec-child-2");
    }

    @Test
    @DisplayName("Multi-instance subprocess collects direct children and grandchildren up to depth two")
    void givenMultiInstanceSubprocess_whenFindRuntimeVariables_thenDescendantsUpToDepthTwoQueried() {
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenReturn(ResponseEntity.ok(
                activityPage(List.of(activity("act-mi", null, "exec-mi-root", "subProcess")))));
        executionResponder = parentId -> switch (parentId) {
            case "exec-mi-root" -> List.of(
                    execution("exec-instance-1", "exec-mi-root"),
                    execution("exec-instance-2", "exec-mi-root"));
            case "exec-instance-1" -> List.of(execution("exec-inner-1", "exec-instance-1"));
            case "exec-instance-2" -> List.of(execution("exec-inner-2", "exec-instance-2"));
            default -> List.of();
        };
        VariableFilter filter = new VariableFilter();
        filter.setActivityInstanceId("act-mi");
        queryResponder = call -> switch (call.request().getExecutionId()) {
            case "exec-mi-root" -> variablePage(List.of(
                    variable("v-root", "pi-1", null, "exec-mi-root", "root")), 1);
            case "exec-instance-1" -> variablePage(List.of(
                    variable("v-1", "pi-1", null, "exec-instance-1", "one")), 1);
            case "exec-instance-2" -> variablePage(List.of(
                    variable("v-2", "pi-1", null, "exec-instance-2", "two")), 1);
            case "exec-inner-1" -> variablePage(List.of(
                    variable("v-3", "pi-1", null, "exec-inner-1", "three")), 1);
            case "exec-inner-2" -> variablePage(List.of(
                    variable("v-4", "pi-1", null, "exec-inner-2", "four")), 1);
            default -> variablePage(List.of(), 0);
        };

        List<VariableInstanceData> result = service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).extracting(VariableInstanceData::getId)
                .containsExactly("v-root", "v-1", "v-2", "v-3", "v-4");
        assertThat(queryCalls.stream().map(call -> call.request().getExecutionId()).distinct().toList())
                .containsExactly("exec-mi-root", "exec-instance-1", "exec-instance-2",
                        "exec-inner-1", "exec-inner-2");
        assertThat(executionQueryCalls).extracting(ExecutionQueryCall::parentId)
                .containsExactly("exec-mi-root", "exec-instance-1", "exec-instance-2");
    }

    @Test
    @DisplayName("Non-scope activity type with child executions is treated as a scope")
    void givenNonScopeTypeWithChildExecutions_whenFindRuntimeVariables_thenChildrenIncluded() {
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenReturn(ResponseEntity.ok(
                activityPage(List.of(activity("act-body", null, "exec-root", "userTask")))));
        executionResponder = parentId -> "exec-root".equals(parentId)
                ? List.of(execution("exec-child", "exec-root"))
                : List.of();
        VariableFilter filter = new VariableFilter();
        filter.setActivityInstanceId("act-body");
        queryResponder = call -> switch (call.request().getExecutionId()) {
            case "exec-root" -> variablePage(List.of(
                    variable("v-root", "pi-1", null, "exec-root", "root")), 1);
            case "exec-child" -> variablePage(List.of(
                    variable("v-child", "pi-1", null, "exec-child", "child")), 1);
            default -> variablePage(List.of(), 0);
        };

        List<VariableInstanceData> result = service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).extracting(VariableInstanceData::getId).containsExactly("v-root", "v-child");
        assertThat(queryCalls.stream().map(call -> call.request().getExecutionId()).distinct().toList())
                .containsExactly("exec-root", "exec-child");
    }

    @Test
    @DisplayName("Scope variables are sorted and paged client-side after merging")
    void givenSubprocessWithPagingAndSort_whenFindRuntimeVariables_thenMergedSortedAndPaged() {
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenReturn(ResponseEntity.ok(
                activityPage(List.of(activity("act-sub", null, "exec-scope", "subProcess")))));
        executionResponder = parentId -> "exec-scope".equals(parentId)
                ? List.of(execution("exec-child", "exec-scope"))
                : List.of();
        VariableFilter filter = new VariableFilter();
        filter.setActivityInstanceId("act-sub");
        filter.setProcessInstanceId("pi-1");
        queryResponder = call -> switch (call.request().getExecutionId()) {
            case "exec-scope" -> variablePage(List.of(
                    variable("var-b", "pi-1", null, "exec-scope", "d"),
                    variable("var-a", "pi-1", null, "exec-scope", "b")), 2);
            case "exec-child" -> variablePage(List.of(
                    variable("var-d", "pi-1", null, "exec-child", "c"),
                    variable("var-c", "pi-1", null, "exec-child", "a")), 2);
            default -> variablePage(List.of(), 0);
        };

        List<VariableInstanceData> result = service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter)
                .setFirstResult(1)
                .setMaxResults(2)
                .setSort(Sort.by(Sort.Direction.DESC, "name")));
        long count = service.getRuntimeVariablesCount(filter);

        assertThat(result).extracting(VariableInstanceData::getId).containsExactly("var-d", "var-a");
        assertThat(count).isEqualTo(4);
        assertThat(queryCalls).hasSize(4).allSatisfy(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isNull();
        });
    }

    @Test
    @DisplayName("Not-found child execution lookup is treated as no children")
    void givenChildExecutionNotFound_whenFindRuntimeVariables_thenScopeExecutionStillQueried() {
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenReturn(ResponseEntity.ok(
                activityPage(List.of(activity("act-sub", null, "exec-scope", "subProcess")))));
        RemoteProcessEngineException notFound = new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find executions");
        org.mockito.Mockito.doThrow(notFound).when(api)
                .queryExecutions(any(), any(), any(), any(), any());
        VariableFilter filter = new VariableFilter();
        filter.setActivityInstanceId("act-sub");
        queryResponder = call -> variablePage(List.of(
                variable("var-1", "pi-1", null, "exec-scope", "amount")), 1);

        List<VariableInstanceData> result = service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getRuntimeVariablesCount(filter);

        assertThat(result).extracting(VariableInstanceData::getId).containsExactly("var-1");
        assertThat(count).isEqualTo(1);
        assertThat(queryCalls).hasSize(2).allSatisfy(call ->
                assertThat(call.request().getExecutionId()).isEqualTo("exec-scope"));
    }

    @Test
    @DisplayName("Historic subprocess scope merges variables from scope and child executions")
    void givenHistoricSubprocessActivity_whenFindHistoricVariablesAndCount_thenScopeAndChildrenMerged() {
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenReturn(ResponseEntity.ok(
                activityPage(List.of(activity("act-sub", null, "exec-scope", "subProcess")))));
        executionResponder = parentId -> "exec-scope".equals(parentId)
                ? List.of(execution("exec-child", "exec-scope"))
                : List.of();
        VariableFilter filter = new VariableFilter();
        filter.setActivityInstanceId("act-sub");
        historicQueryResponder = call -> switch (call.request().getExecutionId()) {
            case "exec-scope" -> variablePage(List.of(
                    variable("hvar-1", "pi-1", null, "exec-scope", "amount")), 1);
            case "exec-child" -> variablePage(List.of(
                    variable("hvar-1", "pi-1", null, "exec-child", "amount"),
                    variable("hvar-2", "pi-1", null, "exec-child", "total")), 2);
            default -> variablePage(List.of(), 0);
        };

        List<HistoricVariableInstanceData> result = service.findHistoricVariables(new VariableLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getHistoricVariablesCount(filter);

        assertThat(result).extracting(HistoricVariableInstanceData::getId)
                .containsExactly("hvar-1", "hvar-2");
        assertThat(count).isEqualTo(2);
        assertThat(historicQueryCalls).hasSize(4);
    }

    @Test
    @DisplayName("Unresolvable activityInstanceId returns empty list and zero count without querying variables")
    void givenUnresolvableActivity_whenFindRuntimeVariablesAndCount_thenEmptyZeroNoVariableQuery() {
        VariableFilter filter = new VariableFilter();
        filter.setActivityInstanceId("act-missing");

        assertThat(service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).isEmpty();
        assertThat(service.getRuntimeVariablesCount(filter)).isZero();
        assertThat(queryCalls).isEmpty();

        when(api.queryHistoricActivityInstances(any(), any(), any())).thenAnswer(invocation ->
                ResponseEntity.ok(activityPage(List.of(activity("act-1", null, " ")))));
        assertThat(service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).isEmpty();
        assertThat(service.getRuntimeVariablesCount(filter)).isZero();
        assertThat(queryCalls).isEmpty();

        RemoteProcessEngineException notFound = new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find an activity instance");
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenThrow(notFound);
        assertThat(service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).isEmpty();
        assertThat(service.getRuntimeVariablesCount(filter)).isZero();
        assertThat(queryCalls).isEmpty();
    }

    @Test
    @DisplayName("Tenant check with processInstanceId allows matching tenant, hides mismatch and treats blank as empty")
    void givenTenantAndProcessInstanceFilter_whenReads_thenProcessInstanceTenantChecked() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableHistoricProcessInstance matching = historicProcess("pi-1", "tenant-a");
        when(api.getHistoricProcessInstance("pi-1")).thenReturn(ResponseEntity.ok(matching));
        VariableFilter filter = new VariableFilter();
        filter.setProcessInstanceId("pi-1");
        queryResponder = call -> variablePage(List.of(variable("var-1", "pi-1", null, "exec-1", "a")), 1);

        assertThat(service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).hasSize(1);
        assertThat(service.getRuntimeVariablesCount(filter)).isEqualTo(1);
        verify(api, times(2)).getHistoricProcessInstance("pi-1");

        queryCalls.clear();
        when(api.getHistoricProcessInstance("pi-1"))
                .thenReturn(ResponseEntity.ok(historicProcess("pi-1", "tenant-b")));
        assertThat(service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).isEmpty();
        assertThat(service.getRuntimeVariablesCount(filter)).isZero();
        assertThat(queryCalls).isEmpty();

        when(tenantProvider.getCurrentUserTenantId()).thenReturn("");
        when(api.getHistoricProcessInstance("pi-1"))
                .thenReturn(ResponseEntity.ok(historicProcess("pi-1", null)));
        assertThat(service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).hasSize(1);

        queryCalls.clear();
        when(tenantProvider.getCurrentUserTenantId()).thenReturn(null);
        assertThat(service.findRuntimeVariables(new VariableLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).hasSize(1);
        assertThat(queryCalls).hasSize(1);
    }

    @Test
    @DisplayName("Without processInstanceId tenant is emulated client-side with cached process-instance lookups")
    void givenTenantWithoutProcessInstanceFilter_whenFindRuntimeVariablesAndCount_thenRowsFilteredByProcessTenant() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableVariableInstanceResponse a1 = variable("var-1", "pi-1", null, "exec-1", "b");
        FlowableVariableInstanceResponse a2 = variable("var-2", "pi-1", null, "exec-1", "a");
        FlowableVariableInstanceResponse b = variable("var-3", "pi-2", null, "exec-2", "c");
        FlowableVariableInstanceResponse noPi = variable("var-4", null, null, "exec-3", "d");
        FlowableVariableInstanceResponse missingPi = variable("var-5", "pi-3", null, "exec-4", "e");
        when(api.getHistoricProcessInstance("pi-1"))
                .thenReturn(ResponseEntity.ok(historicProcess("pi-1", "tenant-a")));
        when(api.getHistoricProcessInstance("pi-2"))
                .thenReturn(ResponseEntity.ok(historicProcess("pi-2", "tenant-b")));
        when(api.getHistoricProcessInstance("pi-3")).thenThrow(new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a process instance with id 'pi-3'."));
        queryResponder = call -> variablePage(List.of(a1, a2, b, noPi, missingPi), 5);

        long count = service.getRuntimeVariablesCount(null);
        List<VariableInstanceData> page = service.findRuntimeVariables(new VariableLoadContext()
                .setFirstResult(0)
                .setMaxResults(1)
                .setSort(Sort.by(Sort.Direction.DESC, "name")));

        assertThat(count).isEqualTo(2);
        assertThat(page).extracting(VariableInstanceData::getId).containsExactly("var-1");
        assertThat(queryCalls).hasSize(2);
        assertThat(queryCalls).allSatisfy(call -> assertThat(call.size()).isEqualTo(500));
        assertThat(queryCalls.get(1).sort()).isEqualTo("variableName");
        assertThat(queryCalls.get(1).order()).isEqualTo("desc");
        verify(api, times(2)).getHistoricProcessInstance("pi-1");
        verify(api, times(2)).getHistoricProcessInstance("pi-2");
        verify(api, times(2)).getHistoricProcessInstance("pi-3");
    }

    @Test
    @DisplayName("Sort maps name to variableName, processInstanceId to itself and unmapped sorts are omitted")
    void givenSorts_whenFindRuntimeVariables_thenSupportedMappedAndUnsupportedOmitted() {
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("name", "variableName");
        expected.put("processInstanceId", "processInstanceId");
        expected.put("type", null);
        expected.put("id", null);
        expected.put("local", null);

        expected.forEach((property, flowableField) -> {
            queryCalls.clear();
            service.findRuntimeVariables(new VariableLoadContext()
                    .setFirstResult(0)
                    .setMaxResults(5)
                    .setSort(Sort.by(Sort.Direction.DESC, property)));

            assertThat(queryCalls).hasSize(1);
            VariableQueryCall call = queryCalls.getFirst();
            if (flowableField == null) {
                assertThat(call.sort()).as("sort for " + property).isNull();
                assertThat(call.order()).as("order for " + property).isNull();
            } else {
                assertThat(call.sort()).as("sort for " + property).isEqualTo(flowableField);
                assertThat(call.order()).as("order for " + property).isEqualTo("desc");
            }
        });
    }

    @Test
    @DisplayName("Partial paging loads all pages in size 500; count uses a one-row page and total")
    void givenPartialPaging_whenFindRuntimeVariables_thenAllPagesLoadedAndCountUsesTotal() {
        queryResponder = call -> {
            if (call.start() == 0) {
                return variablePage(variables(500), 501);
            }
            if (call.start() == 500) {
                return variablePage(List.of(variable("id-500", null, null, null, "last")), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        List<VariableInstanceData> result = service.findRuntimeVariables(new VariableLoadContext().setFirstResult(2));
        long count = service.getRuntimeVariablesCount(null);

        assertThat(result).hasSize(501);
        assertThat(queryCalls).hasSize(3);
        assertThat(queryCalls.subList(0, 2)).allSatisfy(call -> assertThat(call.size()).isEqualTo(500));
        assertThat(queryCalls.get(1).start()).isEqualTo(500);
        assertThat(queryCalls.get(2).start()).isZero();
        assertThat(queryCalls.get(2).size()).isEqualTo(1);
        assertThat(queryCalls.get(2).sort()).isNull();
        assertThat(count).isEqualTo(501);
    }

    @Test
    @DisplayName("No selected engine returns empty/zero/null without HTTP calls for runtime and historic reads")
    void givenNoSelectedEngine_whenReads_thenEmptyZeroNull() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThat(service.findRuntimeVariables(new VariableLoadContext())).isEmpty();
        assertThat(service.getRuntimeVariablesCount(null)).isZero();
        assertThat(service.findRuntimeVariableById("var-1")).isNull();
        assertThat(service.getVariableInstanceBinary("var-1")).isNull();
        assertThat(service.findHistoricVariables(new VariableLoadContext())).isEmpty();
        assertThat(service.getHistoricVariablesCount(null)).isZero();
        assertThat(service.findHistoricVariableById("var-1")).isNull();
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Historic no filter loads a page with explicit paging, no sort, no filters, no tenant and maps rows")
    void givenNoFilterAndNoTenant_whenFindHistoricVariables_thenPageRequestedAndRowsMapped() {
        historicQueryResponder = call -> variablePage(
                List.of(variable("hvar-1", "pi-1", null, "exec-1", "amount")), 1);

        List<HistoricVariableInstanceData> result = service.findHistoricVariables(new VariableLoadContext()
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).extracting(HistoricVariableInstanceData::getId).containsExactly("hvar-1");
        assertThat(result.getFirst().getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(historicQueryCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(10);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
            FlowableVariableQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isNull();
            assertThat(request.getExecutionId()).isNull();
            assertThat(request.getTaskId()).isNull();
            assertThat(request.getVariableName()).isNull();
            assertThat(request.getVariableNameLike()).isNull();
            assertThat(request.getExcludeTaskVariables()).isNull();
            assertThat(request.getExcludeLocalVariables()).isNull();
        });
        assertThat(queryCalls).isEmpty();
    }

    @Test
    @DisplayName("Historic direct filters are sent as query body and blank values are omitted")
    void givenSupportedAndBlankFilters_whenFindHistoricVariablesAndCount_thenRequestPopulated() {
        VariableFilter filter = new VariableFilter();
        filter.setProcessInstanceId("pi-1");
        filter.setExecutionId("exec-1");
        filter.setVariableName("amount");
        historicQueryResponder = call -> variablePage(
                List.of(variable("hvar-1", "pi-1", null, "exec-1", "amount")), 1);

        List<HistoricVariableInstanceData> result = service.findHistoricVariables(new VariableLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getHistoricVariablesCount(filter);

        assertThat(result).hasSize(1);
        assertThat(count).isEqualTo(1);
        assertThat(historicQueryCalls).hasSize(2);
        assertThat(historicQueryCalls).allSatisfy(call -> {
            FlowableVariableQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(request.getExecutionId()).isEqualTo("exec-1");
            assertThat(request.getVariableName()).isEqualTo("amount");
            assertThat(request.getVariableNameLike()).isNull();
            assertThat(request.getExcludeTaskVariables()).isNull();
            assertThat(request.getExcludeLocalVariables()).isNull();
        });

        historicQueryCalls.clear();
        VariableFilter blank = new VariableFilter();
        blank.setProcessInstanceId(" ");
        blank.setExecutionId("");
        blank.setVariableScopeId("  ");
        blank.setVariableName(" ");
        blank.setActivityInstanceId("");
        service.findHistoricVariables(new VariableLoadContext()
                .setFilter(blank)
                .setFirstResult(0)
                .setMaxResults(1));
        assertThat(historicQueryCalls).singleElement().satisfies(call -> {
            FlowableVariableQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isNull();
            assertThat(request.getExecutionId()).isNull();
            assertThat(request.getVariableName()).isNull();
            assertThat(request.getTaskId()).isNull();
        });
    }

    @Test
    @DisplayName("Historic variableScopeId wins over executionId and activityInstanceId; executionId wins over activityInstanceId")
    void givenHistoricScopePrecedence_whenFindHistoricVariables_thenHighestPrecedenceScopeSent() {
        VariableFilter scopeWins = new VariableFilter();
        scopeWins.setVariableScopeId("scope-exec");
        scopeWins.setExecutionId("exec-1");
        scopeWins.setActivityInstanceId("act-1");
        service.findHistoricVariables(new VariableLoadContext().setFilter(scopeWins)
                .setFirstResult(0).setMaxResults(1));

        VariableFilter executionWins = new VariableFilter();
        executionWins.setExecutionId("exec-2");
        executionWins.setActivityInstanceId("act-2");
        service.findHistoricVariables(new VariableLoadContext().setFilter(executionWins)
                .setFirstResult(0).setMaxResults(1));

        assertThat(historicQueryCalls).hasSize(2);
        assertThat(historicQueryCalls.get(0).request().getExecutionId()).isEqualTo("scope-exec");
        assertThat(historicQueryCalls.get(1).request().getExecutionId()).isEqualTo("exec-2");
        verify(api, never()).queryHistoricActivityInstances(any(), any(), any());
    }

    @Test
    @DisplayName("Historic activityInstanceId resolves executionId through historic activity query and combines with processInstanceId")
    void givenHistoricActivityInstance_whenFindHistoricVariablesAndCount_thenExecutionResolvedAndSent() {
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenAnswer(invocation -> {
            activityRequestBody.set(invocation.getArgument(0));
            activityStart.set(invocation.getArgument(1));
            activitySize.set(invocation.getArgument(2));
            return ResponseEntity.ok(activityPage(List.of(activity("act-1", "task-9", "exec-7"))));
        });
        VariableFilter filter = new VariableFilter();
        filter.setActivityInstanceId("act-1");
        filter.setProcessInstanceId("pi-1");
        historicQueryResponder = call -> variablePage(
                List.of(variable("hvar-1", "pi-1", null, "exec-7", "amount")), 1);

        List<HistoricVariableInstanceData> result = service.findHistoricVariables(new VariableLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getHistoricVariablesCount(filter);

        assertThat(result).hasSize(1);
        assertThat(count).isEqualTo(1);
        assertThat(activityRequestBody.get()).containsEntry("activityInstanceId", "act-1")
                .containsEntry("processInstanceId", "pi-1");
        assertThat(activityStart.get()).isZero();
        assertThat(activitySize.get()).isEqualTo(1);
        assertThat(historicQueryCalls).hasSize(2).allSatisfy(call -> {
            assertThat(call.request().getExecutionId()).isEqualTo("exec-7");
            assertThat(call.request().getProcessInstanceId()).isEqualTo("pi-1");
        });
        verify(api, times(2)).queryHistoricActivityInstances(any(), any(), any());
    }

    @Test
    @DisplayName("Unresolvable historic activityInstanceId returns empty list and zero count without querying variables")
    void givenUnresolvableHistoricActivity_whenFindHistoricVariablesAndCount_thenEmptyZeroNoVariableQuery() {
        VariableFilter filter = new VariableFilter();
        filter.setActivityInstanceId("act-missing");

        assertThat(service.findHistoricVariables(new VariableLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).isEmpty();
        assertThat(service.getHistoricVariablesCount(filter)).isZero();
        assertThat(historicQueryCalls).isEmpty();

        RemoteProcessEngineException notFound = new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find an activity instance");
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenThrow(notFound);
        assertThat(service.findHistoricVariables(new VariableLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).isEmpty();
        assertThat(service.getHistoricVariablesCount(filter)).isZero();
        assertThat(historicQueryCalls).isEmpty();
    }

    @Test
    @DisplayName("Historic tenant check with processInstanceId allows matching tenant, hides mismatch and treats blank as empty")
    void givenTenantAndProcessInstanceFilter_whenHistoricReads_thenProcessInstanceTenantChecked() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        when(api.getHistoricProcessInstance("pi-1"))
                .thenReturn(ResponseEntity.ok(historicProcess("pi-1", "tenant-a")));
        VariableFilter filter = new VariableFilter();
        filter.setProcessInstanceId("pi-1");
        historicQueryResponder = call -> variablePage(
                List.of(variable("hvar-1", "pi-1", null, "exec-1", "a")), 1);

        assertThat(service.findHistoricVariables(new VariableLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).hasSize(1);
        assertThat(service.getHistoricVariablesCount(filter)).isEqualTo(1);
        verify(api, times(2)).getHistoricProcessInstance("pi-1");

        historicQueryCalls.clear();
        when(api.getHistoricProcessInstance("pi-1"))
                .thenReturn(ResponseEntity.ok(historicProcess("pi-1", "tenant-b")));
        assertThat(service.findHistoricVariables(new VariableLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).isEmpty();
        assertThat(service.getHistoricVariablesCount(filter)).isZero();
        assertThat(historicQueryCalls).isEmpty();

        when(tenantProvider.getCurrentUserTenantId()).thenReturn("");
        when(api.getHistoricProcessInstance("pi-1"))
                .thenReturn(ResponseEntity.ok(historicProcess("pi-1", null)));
        assertThat(service.findHistoricVariables(new VariableLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).hasSize(1);

        historicQueryCalls.clear();
        when(tenantProvider.getCurrentUserTenantId()).thenReturn(null);
        assertThat(service.findHistoricVariables(new VariableLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).hasSize(1);
        assertThat(historicQueryCalls).hasSize(1);
    }

    @Test
    @DisplayName("Historic tenant without processInstanceId is emulated client-side with cached process-instance lookups")
    void givenTenantWithoutProcessInstanceFilter_whenFindHistoricVariablesAndCount_thenRowsFilteredByProcessTenant() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableVariableInstanceResponse a1 = variable("hvar-1", "pi-1", null, "exec-1", "b");
        FlowableVariableInstanceResponse a2 = variable("hvar-2", "pi-1", null, "exec-1", "a");
        FlowableVariableInstanceResponse b = variable("hvar-3", "pi-2", null, "exec-2", "c");
        FlowableVariableInstanceResponse noPi = variable("hvar-4", null, null, "exec-3", "d");
        FlowableVariableInstanceResponse missingPi = variable("hvar-5", "pi-3", null, "exec-4", "e");
        when(api.getHistoricProcessInstance("pi-1"))
                .thenReturn(ResponseEntity.ok(historicProcess("pi-1", "tenant-a")));
        when(api.getHistoricProcessInstance("pi-2"))
                .thenReturn(ResponseEntity.ok(historicProcess("pi-2", "tenant-b")));
        when(api.getHistoricProcessInstance("pi-3")).thenThrow(new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a process instance with id 'pi-3'."));
        historicQueryResponder = call -> variablePage(List.of(a1, a2, b, noPi, missingPi), 5);

        long count = service.getHistoricVariablesCount(null);
        List<HistoricVariableInstanceData> page = service.findHistoricVariables(new VariableLoadContext()
                .setFirstResult(0)
                .setMaxResults(1)
                .setSort(Sort.by(Sort.Direction.DESC, "name")));

        assertThat(count).isEqualTo(2);
        assertThat(page).extracting(HistoricVariableInstanceData::getId).containsExactly("hvar-1");
        assertThat(historicQueryCalls).hasSize(2);
        assertThat(historicQueryCalls).allSatisfy(call -> assertThat(call.size()).isEqualTo(500));
        assertThat(historicQueryCalls.get(1).sort()).isEqualTo("variableName");
        assertThat(historicQueryCalls.get(1).order()).isEqualTo("desc");
        verify(api, times(2)).getHistoricProcessInstance("pi-1");
        verify(api, times(2)).getHistoricProcessInstance("pi-2");
        verify(api, times(2)).getHistoricProcessInstance("pi-3");
    }

    @Test
    @DisplayName("Historic sort maps name to variableName, processInstanceId to itself and unmapped sorts are omitted")
    void givenHistoricSorts_whenFindHistoricVariables_thenSupportedMappedAndUnsupportedOmitted() {
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("name", "variableName");
        expected.put("processInstanceId", "processInstanceId");
        expected.put("type", null);
        expected.put("value", null);
        expected.put("createTime", null);

        expected.forEach((property, flowableField) -> {
            historicQueryCalls.clear();
            service.findHistoricVariables(new VariableLoadContext()
                    .setFirstResult(0)
                    .setMaxResults(5)
                    .setSort(Sort.by(Sort.Direction.DESC, property)));

            assertThat(historicQueryCalls).hasSize(1);
            VariableQueryCall call = historicQueryCalls.getFirst();
            if (flowableField == null) {
                assertThat(call.sort()).as("sort for " + property).isNull();
                assertThat(call.order()).as("order for " + property).isNull();
            } else {
                assertThat(call.sort()).as("sort for " + property).isEqualTo(flowableField);
                assertThat(call.order()).as("order for " + property).isEqualTo("desc");
            }
        });
    }

    @Test
    @DisplayName("Historic partial paging loads all pages in size 500; count uses a one-row page and total")
    void givenHistoricPartialPaging_whenFindHistoricVariables_thenAllPagesLoadedAndCountUsesTotal() {
        historicQueryResponder = call -> {
            if (call.start() == 0) {
                return variablePage(historicVariables(500), 501);
            }
            if (call.start() == 500) {
                return variablePage(List.of(variable("id-500", null, null, null, "last")), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        List<HistoricVariableInstanceData> result =
                service.findHistoricVariables(new VariableLoadContext().setFirstResult(2));
        long count = service.getHistoricVariablesCount(null);

        assertThat(result).hasSize(501);
        assertThat(historicQueryCalls).hasSize(3);
        assertThat(historicQueryCalls.subList(0, 2)).allSatisfy(call -> assertThat(call.size()).isEqualTo(500));
        assertThat(historicQueryCalls.get(1).start()).isEqualTo(500);
        assertThat(historicQueryCalls.get(2).start()).isZero();
        assertThat(historicQueryCalls.get(2).size()).isEqualTo(1);
        assertThat(historicQueryCalls.get(2).sort()).isNull();
        assertThat(count).isEqualTo(501);
    }

    @Test
    @DisplayName("Historic non-2xx, null body and null response return empty/zero without throwing")
    void givenNonSuccessOrNullBody_whenHistoricReads_thenEmptyZeroReturned() {
        org.mockito.Mockito.doReturn(ResponseEntity.status(500).build())
                .when(api).queryHistoricVariableInstances(any(), any(), any(), any(), any());
        assertThat(service.findHistoricVariables(new VariableLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getHistoricVariablesCount(null)).isZero();

        org.mockito.Mockito.doAnswer(invocation -> ResponseEntity.ok(null))
                .when(api).queryHistoricVariableInstances(any(), any(), any(), any(), any());
        assertThat(service.findHistoricVariables(new VariableLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getHistoricVariablesCount(null)).isZero();

        org.mockito.Mockito.doReturn(null)
                .when(api).queryHistoricVariableInstances(any(), any(), any(), any(), any());
        assertThat(service.findHistoricVariables(new VariableLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getHistoricVariablesCount(null)).isZero();
    }

    @Test
    @DisplayName("Historic connection error throws EngineConnectionFailedException; not-found returns empty/zero; other errors propagate")
    void givenErrors_whenHistoricReads_thenExpectedHandling() {
        historicQueryResponder = call -> {
            throw new RuntimeException(new ConnectException("Connection refused"));
        };
        assertThatThrownBy(() -> service.findHistoricVariables(new VariableLoadContext()
                .setFirstResult(0).setMaxResults(10)))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
        assertThatThrownBy(() -> service.getHistoricVariablesCount(null))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));

        RemoteProcessEngineException notFound = new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find");
        historicQueryResponder = call -> {
            throw notFound;
        };
        assertThat(service.findHistoricVariables(new VariableLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getHistoricVariablesCount(null)).isZero();

        RemoteProcessEngineException badRequest = new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad request")
                .withResponseMessage("Invalid query");
        historicQueryResponder = call -> {
            throw badRequest;
        };
        assertThatThrownBy(() -> service.findHistoricVariables(new VariableLoadContext()
                .setFirstResult(0).setMaxResults(1))).isSameAs(badRequest);
        assertThatThrownBy(() -> service.getHistoricVariablesCount(null)).isSameAs(badRequest);
    }

    @Test
    @DisplayName("Historic composite id makes one targeted query with scope id and variable name")
    void givenHistoricCompositeId_whenFindHistoricVariableById_thenOneTargetedRequestAndMatchByRealId() {
        String executionId = FlowableVariableIdCodec.encode("execution", "exec-1", "amount", "hvar-1");
        String taskId = FlowableVariableIdCodec.encode("task", "task-1", "amount", "hvar-1");
        String processId = FlowableVariableIdCodec.encode("process", "pi-1", "amount", "hvar-1");
        historicQueryResponder = call -> variablePage(List.of(
                variable("hvar-other", "pi-1", null, "exec-1", "amount"),
                variable("hvar-1", "pi-1", null, "exec-1", "amount")), 2);

        service.findHistoricVariableById(executionId);
        service.findHistoricVariableById(taskId);
        service.findHistoricVariableById(processId);

        assertThat(historicQueryCalls).hasSize(3);
        assertThat(historicQueryCalls.get(0).request().getExecutionId()).isEqualTo("exec-1");
        assertThat(historicQueryCalls.get(0).request().getTaskId()).isNull();
        assertThat(historicQueryCalls.get(0).request().getProcessInstanceId()).isNull();
        assertThat(historicQueryCalls.get(0).request().getVariableName()).isEqualTo("amount");
        assertThat(historicQueryCalls.get(0).start()).isZero();
        assertThat(historicQueryCalls.get(0).size()).isEqualTo(500);
        assertThat(historicQueryCalls.get(0).sort()).isNull();
        assertThat(historicQueryCalls.get(1).request().getTaskId()).isEqualTo("task-1");
        assertThat(historicQueryCalls.get(1).request().getExecutionId()).isNull();
        assertThat(historicQueryCalls.get(2).request().getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(historicQueryCalls.get(2).request().getExecutionId()).isNull();
        assertThat(queryCalls).isEmpty();
    }

    @Test
    @DisplayName("Historic composite id matches by name and scope when the real id differs; no match returns null")
    void givenHistoricCompositeId_whenFindHistoricVariableById_thenFallbackMatchAndNotFound() {
        String compositeId = FlowableVariableIdCodec.encode("execution", "exec-1", "amount", "hvar-old");
        historicQueryResponder = call -> variablePage(List.of(
                variable("hvar-new", "pi-1", null, "exec-1", "amount")), 1);
        assertThat(service.findHistoricVariableById(compositeId)).isNotNull();

        historicQueryCalls.clear();
        historicQueryResponder = call -> variablePage(List.of(), 0);
        assertThat(service.findHistoricVariableById(compositeId)).isNull();
        assertThat(historicQueryCalls).hasSize(1);
    }

    @Test
    @DisplayName("Historic onBeforeShow-style reload with the mappable composite id resolves via a targeted request")
    void givenHistoricCompositeIdFromMapper_whenReload_thenResolvedByTargetedRequest() {
        FlowableRestVariable restVariable = new FlowableRestVariable();
        restVariable.setName("amount");
        restVariable.setType("string");
        restVariable.setValue("value");
        FlowableVariableInstanceResponse row = new FlowableVariableInstanceResponse();
        row.setId("hvar-1");
        row.setProcessInstanceId("pi-1");
        row.setExecutionId("exec-1");
        row.setVariable(restVariable);
        String compositeId = FlowableVariableIdCodec.encode("execution", "exec-1", "amount", "hvar-1");
        historicQueryResponder = call -> variablePage(List.of(row), 1);
        when(mapper.toHistoricVariableInstanceData(any())).thenAnswer(invocation -> {
            HistoricVariableInstanceData target = new HistoricVariableInstanceData();
            target.setId(compositeId);
            target.setHistoricVariableInstanceId(compositeId);
            target.setName("amount");
            target.setExecutionId("exec-1");
            return target;
        });

        HistoricVariableInstanceData loaded = service.findHistoricVariableById(compositeId);
        int callsAfterLoad = historicQueryCalls.size();
        HistoricVariableInstanceData reloaded =
                service.findHistoricVariableById(loaded.getHistoricVariableInstanceId());

        assertThat(loaded).isNotNull();
        assertThat(reloaded).isNotNull();
        assertThat(callsAfterLoad).isEqualTo(1);
        assertThat(historicQueryCalls).hasSize(2);
        assertThat(historicQueryCalls.get(1).request().getExecutionId()).isEqualTo("exec-1");
        assertThat(historicQueryCalls.get(1).request().getVariableName()).isEqualTo("amount");
    }

    @Test
    @DisplayName("Malformed historic composite id returns null without HTTP or engine access")
    void givenMalformedHistoricCompositeId_whenFindHistoricVariableById_thenNullWithoutInteractions() {
        assertThat(service.findHistoricVariableById(
                FlowableVariableIdCodec.PREFIX + "broken")).isNull();
        verifyNoInteractions(api, engineService, feignClientProvider, tenantProvider);
    }

    @Test
    @DisplayName("Historic plain id falls back to scanning pages of 500 and matching the real id")
    void givenHistoricPlainId_whenFindHistoricVariableById_thenPagesScanned() {
        historicQueryResponder = call -> {
            if (call.start() == 0) {
                return variablePage(historicVariables(500), 501);
            }
            if (call.start() == 500) {
                return variablePage(List.of(variable("plain-1", "pi-1", null, "exec-1", "x")), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        HistoricVariableInstanceData result = service.findHistoricVariableById("plain-1");

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("plain-1");
        assertThat(historicQueryCalls).hasSize(2);
        assertThat(historicQueryCalls).allSatisfy(call -> {
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isNull();
            assertThat(call.request().getProcessInstanceId()).isNull();
        });
        assertThat(historicQueryCalls.get(1).start()).isEqualTo(500);
    }

    @Test
    @DisplayName("Historic detail checks tenant, handles not-found, non-2xx, null body, connection error and no engine")
    void givenHistoricDetailErrorsAndTenant_whenFindHistoricVariableById_thenExpectedHandling() {
        String compositeId = FlowableVariableIdCodec.encode("execution", "exec-1", "amount", "hvar-1");
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        historicQueryResponder = call -> variablePage(List.of(
                variable("hvar-1", "pi-1", null, "exec-1", "amount")), 1);
        when(api.getHistoricProcessInstance("pi-1"))
                .thenReturn(ResponseEntity.ok(historicProcess("pi-1", "tenant-b")));
        assertThat(service.findHistoricVariableById(compositeId)).isNull();

        when(api.getHistoricProcessInstance("pi-1"))
                .thenReturn(ResponseEntity.ok(historicProcess("pi-1", "tenant-a")));
        assertThat(service.findHistoricVariableById(compositeId)).isNotNull();

        org.mockito.Mockito.doThrow(new RemoteProcessEngineException("Not found")
                        .withEngineExceptionType("Not found")
                        .withResponseMessage("Could not find"))
                .when(api).queryHistoricVariableInstances(any(), any(), any(), any(), any());
        assertThat(service.findHistoricVariableById(compositeId)).isNull();

        org.mockito.Mockito.doReturn(ResponseEntity.status(500).build())
                .when(api).queryHistoricVariableInstances(any(), any(), any(), any(), any());
        assertThat(service.findHistoricVariableById(compositeId)).isNull();

        org.mockito.Mockito.doAnswer(invocation -> ResponseEntity.ok(null))
                .when(api).queryHistoricVariableInstances(any(), any(), any(), any(), any());
        assertThat(service.findHistoricVariableById(compositeId)).isNull();

        org.mockito.Mockito.doThrow(new RuntimeException(new ConnectException("Connection refused")))
                .when(api).queryHistoricVariableInstances(any(), any(), any(), any(), any());
        assertThatThrownBy(() -> service.findHistoricVariableById(compositeId))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));

        when(engineService.getSelectedEngine()).thenReturn(null);
        assertThat(service.findHistoricVariableById(compositeId)).isNull();
    }

    @Test
    @DisplayName("Historic detail with no selected engine returns null without HTTP calls")
    void givenNoSelectedEngine_whenFindHistoricVariableById_thenNull() {
        when(engineService.getSelectedEngine()).thenReturn(null);
        assertThat(service.findHistoricVariableById("hvar-1")).isNull();
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Non-2xx, null body and null response return empty/zero for list and count without throwing")
    void givenNonSuccessOrNullBody_whenRuntimeReads_thenEmptyZeroReturned() {
        org.mockito.Mockito.doReturn(ResponseEntity.status(500).build())
                .when(api).queryVariableInstances(any(), any(), any(), any(), any());
        assertThat(service.findRuntimeVariables(new VariableLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getRuntimeVariablesCount(null)).isZero();

        org.mockito.Mockito.doAnswer(invocation -> ResponseEntity.ok(null))
                .when(api).queryVariableInstances(any(), any(), any(), any(), any());
        assertThat(service.findRuntimeVariables(new VariableLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getRuntimeVariablesCount(null)).isZero();

        org.mockito.Mockito.doReturn(null)
                .when(api).queryVariableInstances(any(), any(), any(), any(), any());
        assertThat(service.findRuntimeVariables(new VariableLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getRuntimeVariablesCount(null)).isZero();
    }

    @Test
    @DisplayName("Connection error throws EngineConnectionFailedException; not-found returns empty/zero; other errors propagate")
    void givenErrors_whenRuntimeReads_thenExpectedHandling() {
        RuntimeException connectionFailure = new RuntimeException(new ConnectException("Connection refused"));
        queryResponder = call -> {
            throw connectionFailure;
        };
        assertThatThrownBy(() -> service.findRuntimeVariables(new VariableLoadContext()
                .setFirstResult(0).setMaxResults(10)))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
        assertThatThrownBy(() -> service.getRuntimeVariablesCount(null))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));

        RemoteProcessEngineException notFound = new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find");
        queryResponder = call -> {
            throw notFound;
        };
        assertThat(service.findRuntimeVariables(new VariableLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getRuntimeVariablesCount(null)).isZero();

        RemoteProcessEngineException badRequest = new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad request")
                .withResponseMessage("Invalid query");
        queryResponder = call -> {
            throw badRequest;
        };
        assertThatThrownBy(() -> service.findRuntimeVariables(new VariableLoadContext()
                .setFirstResult(0).setMaxResults(1))).isSameAs(badRequest);
        assertThatThrownBy(() -> service.getRuntimeVariablesCount(null)).isSameAs(badRequest);
    }

    @Test
    @DisplayName("Composite id makes one targeted query with scope id and variable name")
    void givenCompositeId_whenFindRuntimeVariableById_thenOneTargetedRequestAndMatchByRealId() {
        String executionId = FlowableVariableIdCodec.encode("execution", "exec-1", "amount", "var-1");
        String taskId = FlowableVariableIdCodec.encode("task", "task-1", "amount", "var-1");
        String processId = FlowableVariableIdCodec.encode("process", "pi-1", "amount", "var-1");
        queryResponder = call -> variablePage(List.of(
                variable("var-other", "pi-1", null, "exec-1", "amount"),
                variable("var-1", "pi-1", null, "exec-1", "amount")), 2);

        service.findRuntimeVariableById(executionId);
        service.findRuntimeVariableById(taskId);
        service.findRuntimeVariableById(processId);

        assertThat(queryCalls).hasSize(3);
        assertThat(queryCalls.get(0).request().getExecutionId()).isEqualTo("exec-1");
        assertThat(queryCalls.get(0).request().getTaskId()).isNull();
        assertThat(queryCalls.get(0).request().getProcessInstanceId()).isNull();
        assertThat(queryCalls.get(0).request().getVariableName()).isEqualTo("amount");
        assertThat(queryCalls.get(0).start()).isZero();
        assertThat(queryCalls.get(0).size()).isEqualTo(500);
        assertThat(queryCalls.get(0).sort()).isNull();
        assertThat(queryCalls.get(1).request().getTaskId()).isEqualTo("task-1");
        assertThat(queryCalls.get(1).request().getExecutionId()).isNull();
        assertThat(queryCalls.get(2).request().getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(queryCalls.get(2).request().getExecutionId()).isNull();
    }

    @Test
    @DisplayName("Composite id matches by name and scope when the real id differs; no match returns null")
    void givenCompositeId_whenFindRuntimeVariableById_thenFallbackMatchAndNotFound() {
        String compositeId = FlowableVariableIdCodec.encode("execution", "exec-1", "amount", "var-old");
        queryResponder = call -> variablePage(List.of(
                variable("var-new", "pi-1", null, "exec-1", "amount")), 1);
        assertThat(service.findRuntimeVariableById(compositeId)).isNotNull();

        queryCalls.clear();
        queryResponder = call -> variablePage(List.of(), 0);
        assertThat(service.findRuntimeVariableById(compositeId)).isNull();
        assertThat(queryCalls).hasSize(1);
    }

    @Test
    @DisplayName("Malformed composite id returns null without HTTP or engine access")
    void givenMalformedCompositeId_whenFindRuntimeVariableById_thenNullWithoutInteractions() {
        assertThat(service.findRuntimeVariableById(
                FlowableVariableIdCodec.PREFIX + "broken")).isNull();
        verifyNoInteractions(api, engineService, feignClientProvider, tenantProvider);
    }

    @Test
    @DisplayName("Plain id falls back to scanning pages of 500 and matching the real id")
    void givenPlainId_whenFindRuntimeVariableById_thenPagesScanned() {
        queryResponder = call -> {
            if (call.start() == 0) {
                return variablePage(variables(500), 501);
            }
            if (call.start() == 500) {
                return variablePage(List.of(variable("plain-1", "pi-1", null, "exec-1", "x")), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        VariableInstanceData result = service.findRuntimeVariableById("plain-1");

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("plain-1");
        assertThat(queryCalls).hasSize(2);
        assertThat(queryCalls).allSatisfy(call -> {
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isNull();
            assertThat(call.request().getProcessInstanceId()).isNull();
        });
        assertThat(queryCalls.get(1).start()).isEqualTo(500);
    }

    @Test
    @DisplayName("Single variable detail checks tenant, handles not-found, non-2xx, null body and connection error")
    void givenDetailErrorsAndTenant_whenFindRuntimeVariableById_thenExpectedHandling() {
        String compositeId = FlowableVariableIdCodec.encode("execution", "exec-1", "amount", "var-1");
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        queryResponder = call -> variablePage(List.of(
                variable("var-1", "pi-1", null, "exec-1", "amount")), 1);
        when(api.getHistoricProcessInstance("pi-1"))
                .thenReturn(ResponseEntity.ok(historicProcess("pi-1", "tenant-b")));
        assertThat(service.findRuntimeVariableById(compositeId)).isNull();

        when(api.getHistoricProcessInstance("pi-1"))
                .thenReturn(ResponseEntity.ok(historicProcess("pi-1", "tenant-a")));
        assertThat(service.findRuntimeVariableById(compositeId)).isNotNull();

        org.mockito.Mockito.doThrow(new RemoteProcessEngineException("Not found")
                        .withEngineExceptionType("Not found")
                        .withResponseMessage("Could not find"))
                .when(api).queryVariableInstances(any(), any(), any(), any(), any());
        assertThat(service.findRuntimeVariableById(compositeId)).isNull();

        org.mockito.Mockito.doReturn(ResponseEntity.status(500).build())
                .when(api).queryVariableInstances(any(), any(), any(), any(), any());
        assertThat(service.findRuntimeVariableById(compositeId)).isNull();

        org.mockito.Mockito.doAnswer(invocation -> ResponseEntity.ok(null))
                .when(api).queryVariableInstances(any(), any(), any(), any(), any());
        assertThat(service.findRuntimeVariableById(compositeId)).isNull();

        org.mockito.Mockito.doThrow(new RuntimeException(new ConnectException("Connection refused")))
                .when(api).queryVariableInstances(any(), any(), any(), any(), any());
        assertThatThrownBy(() -> service.findRuntimeVariableById(compositeId))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    @Test
    @DisplayName("Binary data returns a ByteArrayResource for bytes including empty data")
    void givenBinaryResponse_whenGetVariableInstanceBinary_thenResourceReturned() throws Exception {
        byte[] bytes = new byte[]{0, 1, 2, (byte) 255};
        when(api.getVariableInstanceBinary("var-1")).thenReturn(ResponseEntity.ok(bytes));
        when(api.getVariableInstanceBinary("var-empty")).thenReturn(ResponseEntity.ok(new byte[0]));

        Resource resource = service.getVariableInstanceBinary("var-1");
        Resource empty = service.getVariableInstanceBinary("var-empty");

        assertThat(resource).isNotNull();
        assertThat(resource.getContentAsByteArray()).containsExactly(bytes);
        assertThat(empty).isNotNull();
        assertThat(empty.getContentAsByteArray()).isEmpty();
        verify(api, times(2)).getVariableInstanceBinary(any());
    }

    @Test
    @DisplayName("Binary not-found, non-2xx, null body and missing stream return null; connection error throws")
    void givenBinaryErrors_whenGetVariableInstanceBinary_thenExpectedHandling() {
        when(api.getVariableInstanceBinary("not-found")).thenThrow(new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a variable instance with id 'not-found'."));
        when(api.getVariableInstanceBinary("no-stream")).thenThrow(new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad request")
                .withResponseMessage("Variable instance 'no-stream' does not have a binary data stream"));
        when(api.getVariableInstanceBinary("non-2xx")).thenReturn(ResponseEntity.status(500).build());
        when(api.getVariableInstanceBinary("null-body")).thenAnswer(invocation -> ResponseEntity.ok(null));
        when(api.getVariableInstanceBinary("null-response")).thenReturn(null);
        when(api.getVariableInstanceBinary("connection"))
                .thenThrow(new RuntimeException(new ConnectException("Connection refused")));

        assertThat(service.getVariableInstanceBinary("not-found")).isNull();
        assertThat(service.getVariableInstanceBinary("no-stream")).isNull();
        assertThat(service.getVariableInstanceBinary("non-2xx")).isNull();
        assertThat(service.getVariableInstanceBinary("null-body")).isNull();
        assertThat(service.getVariableInstanceBinary("null-response")).isNull();
        assertThatThrownBy(() -> service.getVariableInstanceBinary("connection"))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    @Test
    @DisplayName("All write methods fail fast until phase 4 without HTTP calls")
    void givenWriteMethods_whenInvoked_thenUnsupportedOperationExceptionWithPhase4AndNoHttp() {
        VariableInstanceData variable = new VariableInstanceData();
        assertThatThrownBy(() -> service.updateVariableLocal(variable))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        assertThatThrownBy(() -> service.removeVariableLocal(variable))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        assertThatThrownBy(() -> service.removeVariablesLocal(Set.of(variable)))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        assertThatThrownBy(() -> service.updateVariableBinary(variable, null))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        verifyNoInteractions(api, engineService, feignClientProvider, tenantProvider);
    }

    private static FlowableDataResponse<FlowableVariableInstanceResponse> variablePage(
            List<FlowableVariableInstanceResponse> rows, long total) {
        FlowableDataResponse<FlowableVariableInstanceResponse> response = new FlowableDataResponse<>();
        response.setData(rows);
        response.setTotal(total);
        response.setSize(rows.size());
        return response;
    }

    private static List<FlowableVariableInstanceResponse> variables(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> variable("id-" + index, "pi-" + index, null, "exec-" + index, "name-" + index))
                .toList();
    }

    private static List<FlowableVariableInstanceResponse> historicVariables(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> variable("hid-" + index, "pi-" + index, null, "exec-" + index, "name-" + index))
                .toList();
    }

    private static FlowableVariableInstanceResponse variable(String id, String processInstanceId, String taskId,
                                                             String executionId, String name) {
        FlowableRestVariable restVariable = new FlowableRestVariable();
        restVariable.setName(name);
        restVariable.setType("string");
        restVariable.setValue("value");
        FlowableVariableInstanceResponse response = new FlowableVariableInstanceResponse();
        response.setId(id);
        response.setProcessInstanceId(processInstanceId);
        response.setTaskId(taskId);
        response.setExecutionId(executionId);
        response.setVariable(restVariable);
        return response;
    }

    private static FlowableDataResponse<FlowableHistoricActivityInstance> activityPage(
            List<FlowableHistoricActivityInstance> rows) {
        FlowableDataResponse<FlowableHistoricActivityInstance> response = new FlowableDataResponse<>();
        response.setData(rows);
        response.setTotal(rows.size());
        response.setSize(rows.size());
        return response;
    }

    private static FlowableHistoricActivityInstance activity(String id, String taskId, String executionId) {
        FlowableHistoricActivityInstance activity = new FlowableHistoricActivityInstance();
        activity.setId(id);
        activity.setTaskId(taskId);
        activity.setExecutionId(executionId);
        return activity;
    }

    private static FlowableHistoricActivityInstance activity(String id, String taskId, String executionId,
                                                             String activityType) {
        FlowableHistoricActivityInstance activity = activity(id, taskId, executionId);
        activity.setActivityType(activityType);
        return activity;
    }

    private static FlowableDataResponse<FlowableExecution> executionPage(List<FlowableExecution> rows) {
        FlowableDataResponse<FlowableExecution> response = new FlowableDataResponse<>();
        response.setData(rows);
        response.setTotal(rows.size());
        response.setSize(rows.size());
        return response;
    }

    private static FlowableExecution execution(String id, String parentId) {
        FlowableExecution execution = new FlowableExecution();
        execution.setId(id);
        execution.setParentId(parentId);
        return execution;
    }

    private static FlowableHistoricProcessInstance historicProcess(String id, String tenantId) {
        FlowableHistoricProcessInstance process = new FlowableHistoricProcessInstance();
        process.setId(id);
        process.setTenantId(tenantId);
        return process;
    }

    private static VariableQueryCall variableQueryCall(InvocationOnMock invocation) {
        return new VariableQueryCall(invocation.getArgument(0), invocation.getArgument(1),
                invocation.getArgument(2), invocation.getArgument(3), invocation.getArgument(4));
    }

    private record VariableQueryCall(FlowableVariableQueryRequest request, Integer start, Integer size,
                                     String sort, String order) {
    }

    private record ExecutionQueryCall(String parentId, Integer start, Integer size) {
    }
}
