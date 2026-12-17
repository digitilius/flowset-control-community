/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.activity.impl;

import feign.RequestInterceptor;
import io.flowset.control.entity.activity.ActivityInstanceTreeItem;
import io.flowset.control.entity.activity.ActivityShortData;
import io.flowset.control.entity.activity.HistoricActivityInstanceData;
import io.flowset.control.entity.activity.ProcessActivityStatistics;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.ActivityFilter;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableActivityMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableActivityInstanceQueryRequest;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableExecution;
import io.flowset.control.restsupport.flowable.FlowableExecutionQueryRequest;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableHistoricActivityInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricActivityInstanceQueryRequest;
import io.flowset.control.restsupport.flowable.FlowableHistoricProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.service.activity.ActivityLoadContext;
import io.flowset.control.service.activity.ActivityService;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.jmix.core.Sort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.http.ResponseEntity;

import java.lang.reflect.Method;
import java.net.ConnectException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FlowableActivityServiceImplTest {

    private final FlowableProcessApiClient api = mock(FlowableProcessApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableActivityMapper mapper = mock(FlowableActivityMapper.class);
    private final RequestInterceptor lockAware = template -> {
    };
    private final AtomicReference<FeignClientCreationContext<?>> capturedContext = new AtomicReference<>();
    private final List<HistoricQueryCall> historicCalls = new ArrayList<>();
    private final List<ActivityQueryCall> activityCalls = new ArrayList<>();
    private final List<ExecutionQueryCall> executionCalls = new ArrayList<>();
    private final List<String> historicProcessCalls = new ArrayList<>();

    private BpmEngine engine;
    private FlowableActivityServiceImpl service;
    private Function<HistoricQueryCall, FlowableDataResponse<FlowableHistoricActivityInstance>> historicResponder;
    private Function<ActivityQueryCall, FlowableDataResponse<FlowableHistoricActivityInstance>> activityResponder;
    private Function<ExecutionQueryCall, FlowableDataResponse<FlowableExecution>> executionResponder;
    private Function<String, ResponseEntity<FlowableHistoricProcessInstance>> historicProcessResponder;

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
        when(mapper.toActivityShortData(any())).thenAnswer(invocation -> {
            FlowableHistoricActivityInstance source = invocation.getArgument(0);
            if (source == null) {
                return null;
            }
            ActivityShortData target = new ActivityShortData();
            target.setInternalId(source.getId());
            target.setActivityId(source.getActivityId());
            target.setActivityName(source.getActivityName());
            target.setActivityType(source.getActivityType());
            target.setCalledProcessInstanceId(source.getCalledProcessInstanceId());
            return target;
        });
        when(mapper.toHistoricActivityData(any())).thenAnswer(invocation -> {
            FlowableHistoricActivityInstance source = invocation.getArgument(0);
            if (source == null) {
                return null;
            }
            HistoricActivityInstanceData target = new HistoricActivityInstanceData();
            target.setId(source.getId());
            target.setActivityInstanceId(source.getId());
            target.setActivityId(source.getActivityId());
            target.setActivityName(source.getActivityName());
            target.setActivityType(source.getActivityType());
            target.setProcessDefinitionId(source.getProcessDefinitionId());
            target.setProcessInstanceId(source.getProcessInstanceId());
            target.setExecutionId(source.getExecutionId());
            target.setTaskId(source.getTaskId());
            target.setCalledProcessInstanceId(source.getCalledProcessInstanceId());
            return target;
        });
        when(mapper.createStatistics(anyString(), anyInt())).thenAnswer(invocation -> {
            ProcessActivityStatistics target = new ProcessActivityStatistics();
            target.setActivityId(invocation.getArgument(0));
            target.setInstanceCount(invocation.getArgument(1));
            target.setFailedJobCount(0);
            target.setIncidents(List.of());
            return target;
        });

        when(mapper.toTreeItem(any())).thenAnswer(invocation -> {
            FlowableHistoricActivityInstance source = invocation.getArgument(0);
            if (source == null) {
                return null;
            }
            ActivityInstanceTreeItem target = new ActivityInstanceTreeItem();
            target.setActivityInstanceId(source.getId());
            target.setActivityId(source.getActivityId());
            target.setActivityName(source.getActivityName());
            target.setActivityType(source.getActivityType());
            target.setProcessInstanceId(source.getProcessInstanceId());
            target.setProcessDefinitionId(source.getProcessDefinitionId());
            target.setExecutionIds(source.getExecutionId() != null && !source.getExecutionId().isBlank()
                    ? List.of(source.getExecutionId()) : List.of());
            target.setTransition(false);
            return target;
        });
        when(mapper.createRootTreeItem(anyString(), any())).thenAnswer(invocation -> {
            String processInstanceId = invocation.getArgument(0);
            String label = invocation.getArgument(1);
            ActivityInstanceTreeItem target = new ActivityInstanceTreeItem();
            target.setParentActivityInstance(null);
            target.setActivityInstanceId(null);
            target.setActivityId(processInstanceId);
            target.setActivityName(label);
            target.setActivityType("processDefinition");
            target.setExecutionIds(processInstanceId != null ? List.of(processInstanceId) : List.of());
            target.setTransition(false);
            return target;
        });

        historicCalls.clear();
        activityCalls.clear();
        executionCalls.clear();
        historicProcessCalls.clear();
        historicResponder = call -> historicPage(List.of(), 0);
        activityResponder = call -> activityPage(List.of(), 0);
        executionResponder = call -> executionPage(List.of(), 0);
        historicProcessResponder = id -> ResponseEntity.ok(null);
        when(api.queryHistoricActivityInstances(any(FlowableHistoricActivityInstanceQueryRequest.class),
                any(), any(), any(), any())).thenAnswer(invocation -> {
            HistoricQueryCall call = historicQueryCall(invocation);
            historicCalls.add(call);
            return ResponseEntity.ok(historicResponder.apply(call));
        });
        when(api.queryActivityInstances(any(FlowableActivityInstanceQueryRequest.class),
                any(), any(), any(), any())).thenAnswer(invocation -> {
            ActivityQueryCall call = activityQueryCall(invocation);
            activityCalls.add(call);
            return ResponseEntity.ok(activityResponder.apply(call));
        });
        when(api.queryExecutions(any(FlowableExecutionQueryRequest.class),
                any(), any(), any(), any())).thenAnswer(invocation -> {
            ExecutionQueryCall call = executionQueryCall(invocation);
            executionCalls.add(call);
            return ResponseEntity.ok(executionResponder.apply(call));
        });
        when(api.getHistoricProcessInstance(anyString())).thenAnswer(invocation -> {
            String processInstanceId = invocation.getArgument(0);
            historicProcessCalls.add(processInstanceId);
            return historicProcessResponder.apply(processInstanceId);
        });

        service = new FlowableActivityServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, mapper);
    }

    @Test
    @DisplayName("Selected engine client uses Flowable decoder and lock-aware authentication")
    void givenSelectedEngine_whenCreateClient_thenFlowableDecoderAndLockAwareAuthUsed() {
        service.getHistoryActivitiesCount(null);

        assertThat(capturedContext.get().getClientClass()).isEqualTo(FlowableProcessApiClient.class);
        assertThat(capturedContext.get().getUrl()).isEqualTo("http://localhost:8080/process-api");
        assertThat(capturedContext.get().getErrorDecoder()).isInstanceOf(FlowableFeignErrorDecoder.class);
        assertThat(capturedContext.get().getRequestInterceptor()).isSameAs(lockAware);
        assertThat(capturedContext.get().getConnectTimeout()).isNull();
        assertThat(capturedContext.get().getReadTimeout()).isNull();
    }

    @Test
    @DisplayName("Running and finished activities send finished flag, process instance, tenant, pages of 500 and exclude sequence flows")
    void givenRunningAndFinishedActivities_whenFind_thenRequestsFiltersAndSequenceFlowsExcluded() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableHistoricActivityInstance userTask = activity("act-1", "approve", "userTask");
        FlowableHistoricActivityInstance sequenceFlow = activity("act-2", "flow", "sequenceFlow");
        FlowableHistoricActivityInstance artificialFlow = activity("act-3", "_flow_task_a__task_b_", " ");
        FlowableHistoricActivityInstance blankTypeTask = activity("act-4", "emptyTask", " ");
        historicResponder = call -> historicPage(
                List.of(userTask, sequenceFlow, artificialFlow, blankTypeTask), 4);

        List<ActivityShortData> running = service.findRunningActivities("pi-1");
        List<ActivityShortData> finished = service.findFinishedActivities("pi-1");

        assertThat(running).extracting(ActivityShortData::getInternalId).containsExactly("act-1", "act-4");
        assertThat(finished).extracting(ActivityShortData::getInternalId).containsExactly("act-1", "act-4");
        assertThat(running.getFirst().getActivityId()).isEqualTo("approve");
        assertThat(running.getFirst().getActivityName()).isEqualTo("name-act-1");
        assertThat(running.getFirst().getActivityType()).isEqualTo("userTask");
        assertThat(historicCalls).hasSize(2);
        assertThat(historicCalls.get(0).request().getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(historicCalls.get(0).request().getFinished()).isFalse();
        assertThat(historicCalls.get(0).request().getTenantId()).isEqualTo("tenant-a");
        assertThat(historicCalls.get(1).request().getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(historicCalls.get(1).request().getFinished()).isTrue();
        assertThat(historicCalls.get(1).request().getTenantId()).isEqualTo("tenant-a");
        assertThat(historicCalls).allSatisfy(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
        });
    }

    @Test
    @DisplayName("Running activities read multiple pages of 500 and stop when total is reached")
    void givenMultipleRawPages_whenFindRunningActivities_thenAllPagesReadAndSequenceFlowsExcluded() {
        List<FlowableHistoricActivityInstance> firstPage = new ArrayList<>(rawActivities(500));
        firstPage.set(0, activity("flow-0", "flow", "sequenceFlow"));
        historicResponder = call -> {
            if (call.start() == 0) {
                return historicPage(firstPage, 501);
            }
            if (call.start() == 500) {
                return historicPage(List.of(activity("id-500", "task-500", "userTask")), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        List<ActivityShortData> result = service.findRunningActivities("pi-1");

        assertThat(result).hasSize(500);
        assertThat(result).extracting(ActivityShortData::getInternalId)
                .doesNotContain("flow-0")
                .contains("id-1", "id-500");
        assertThat(historicCalls).hasSize(2);
        assertThat(historicCalls.get(0).start()).isZero();
        assertThat(historicCalls.get(1).start()).isEqualTo(500);
        assertThat(historicCalls).allSatisfy(call -> assertThat(call.size()).isEqualTo(500));
    }

    @Test
    @DisplayName("History list sends non-blank processInstanceId and tenant, omits blank filter")
    void givenFilterAndTenant_whenFindAllHistoryActivities_thenRequestPopulated() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        ActivityFilter filter = new ActivityFilter();
        filter.setProcessInstanceId("pi-1");
        historicResponder = call -> historicPage(List.of(activity("act-1", "task", "userTask")), 1);

        List<HistoricActivityInstanceData> result = service.findAllHistoryActivities(new ActivityLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).hasSize(1);
        assertThat(historicCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(call.request().getTenantId()).isEqualTo("tenant-a");
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
        });

        historicCalls.clear();
        ActivityFilter blank = new ActivityFilter();
        blank.setProcessInstanceId(" ");
        service.findAllHistoryActivities(new ActivityLoadContext()
                .setFilter(blank)
                .setFirstResult(0)
                .setMaxResults(1));
        assertThat(historicCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getProcessInstanceId()).isNull();
            assertThat(call.request().getTenantId()).isEqualTo("tenant-a");
        });

        historicCalls.clear();
        when(tenantProvider.getCurrentUserTenantId()).thenReturn(null);
        service.findAllHistoryActivities(new ActivityLoadContext()
                .setFirstResult(0).setMaxResults(1));
        assertThat(historicCalls).singleElement()
                .satisfies(call -> assertThat(call.request().getTenantId()).isNull());
    }

    @Test
    @DisplayName("History sort properties map to Flowable sort names; unsupported and later orders are dropped")
    void givenSorts_whenFindAllHistoryActivities_thenSupportedPropertyMapped() {
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("activityInstanceId", "activityInstanceId");
        expected.put("id", "activityInstanceId");
        expected.put("activityId", "activityId");
        expected.put("activityType", "activityType");
        expected.put("activityName", "activityName");
        expected.put("startTime", "startTime");
        expected.put("endTime", "endTime");
        expected.put("durationInMillis", "duration");
        expected.put("executionId", "executionId");
        expected.put("processInstanceId", "processInstanceId");
        expected.put("processDefinitionId", "processDefinitionId");
        expected.put("tenantId", "tenantId");
        expected.put("assignee", null);

        expected.forEach((property, flowableField) -> {
            historicCalls.clear();
            service.findAllHistoryActivities(new ActivityLoadContext()
                    .setFirstResult(0)
                    .setMaxResults(5)
                    .setSort(Sort.by(Sort.Direction.DESC, property)));

            assertThat(historicCalls).hasSize(1);
            HistoricQueryCall call = historicCalls.getFirst();
            if (flowableField == null) {
                assertThat(call.sort()).as("sort for " + property).isNull();
                assertThat(call.order()).as("order for " + property).isNull();
            } else {
                assertThat(call.sort()).as("sort for " + property).isEqualTo(flowableField);
                assertThat(call.order()).as("order for " + property).isEqualTo("desc");
            }
        });

        historicCalls.clear();
        service.findAllHistoryActivities(new ActivityLoadContext()
                .setFirstResult(0)
                .setMaxResults(5)
                .setSort(Sort.by(Sort.Order.asc("unknown"), Sort.Order.desc("startTime"),
                        Sort.Order.asc("activityId"))));
        assertThat(historicCalls).singleElement().satisfies(call -> {
            assertThat(call.sort()).isEqualTo("startTime");
            assertThat(call.order()).isEqualTo("desc");
        });
    }

    @Test
    @DisplayName("History paging reads raw pages of 500, drops sequence flows and applies the window to filtered rows")
    void givenPagingWithSequenceFlows_whenFindAllHistoryActivities_thenWindowAppliedOverFilteredRows() {
        List<FlowableHistoricActivityInstance> firstPage = new ArrayList<>();
        firstPage.add(activity("flow-0", "flow", "sequenceFlow"));
        firstPage.addAll(rawActivities(499, "id-"));
        historicResponder = call -> {
            if (call.start() == 0) {
                return historicPage(firstPage, 501);
            }
            if (call.start() == 500) {
                return historicPage(List.of(activity("id-499", "task-499", "userTask")), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        List<HistoricActivityInstanceData> result = service.findAllHistoryActivities(new ActivityLoadContext()
                .setFirstResult(2)
                .setMaxResults(3)
                .setSort(Sort.by(Sort.Direction.ASC, "startTime")));

        assertThat(result).extracting(HistoricActivityInstanceData::getId)
                .containsExactly("id-2", "id-3", "id-4");
        assertThat(historicCalls).hasSize(2);
        assertThat(historicCalls.get(0).start()).isZero();
        assertThat(historicCalls.get(1).start()).isEqualTo(500);
        assertThat(historicCalls).allSatisfy(call -> {
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isEqualTo("startTime");
            assertThat(call.order()).isEqualTo("asc");
        });
    }

    @Test
    @DisplayName("Unpaged history list returns all filtered rows across pages")
    void givenNoPaging_whenFindAllHistoryActivities_thenAllFilteredRowsReturned() {
        List<FlowableHistoricActivityInstance> firstPage = new ArrayList<>(rawActivities(500));
        firstPage.set(0, activity("flow-0", "flow", "sequenceFlow"));
        historicResponder = call -> {
            if (call.start() == 0) {
                return historicPage(firstPage, 501);
            }
            if (call.start() == 500) {
                return historicPage(List.of(activity("id-500", "task-500", "userTask")), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        List<HistoricActivityInstanceData> result = service.findAllHistoryActivities(new ActivityLoadContext());

        assertThat(result).hasSize(500);
        assertThat(result).extracting(HistoricActivityInstanceData::getId)
                .doesNotContain("flow-0")
                .contains("id-1", "id-500");
    }

    @Test
    @DisplayName("History count reads pages of 500 and counts only non-sequence-flow rows")
    void givenSequenceFlowsAcrossPages_whenGetHistoryActivitiesCount_thenFilteredCountReturned() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        List<FlowableHistoricActivityInstance> firstPage = new ArrayList<>(rawActivities(500));
        firstPage.set(0, activity("flow-0", "flow", "sequenceFlow"));
        firstPage.set(1, activity("flow-1", "_flow_a__b_", " "));
        historicResponder = call -> {
            if (call.start() == 0) {
                return historicPage(firstPage, 501);
            }
            if (call.start() == 500) {
                return historicPage(List.of(activity("id-500", "task-500", "userTask")), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };
        ActivityFilter filter = new ActivityFilter();
        filter.setProcessInstanceId("pi-1");

        long count = service.getHistoryActivitiesCount(filter);

        assertThat(count).isEqualTo(499);
        assertThat(historicCalls).hasSize(2);
        assertThat(historicCalls).allSatisfy(call -> {
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.request().getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(call.request().getTenantId()).isEqualTo("tenant-a");
        });
    }

    @Test
    @DisplayName("History count with null filter omits processInstanceId")
    void givenNullFilter_whenGetHistoryActivitiesCount_thenOnlyTenantApplied() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("");
        historicResponder = call -> historicPage(List.of(activity("act-1", "task", "userTask")), 1);

        assertThat(service.getHistoryActivitiesCount(null)).isEqualTo(1);
        assertThat(historicCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getProcessInstanceId()).isNull();
            assertThat(call.request().getTenantId()).isEmpty();
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
        });
    }

    @Test
    @DisplayName("Find by id queries activityInstanceId with one-row page and tenant and maps exact match")
    void givenActivityId_whenFindById_thenExactQueryAndMappedRowReturned() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableHistoricActivityInstance row = activity("act-1", "approve", "userTask");
        row.setTenantId("tenant-a");
        row.setTaskId("task-1");
        historicResponder = call -> historicPage(List.of(row), 1);

        HistoricActivityInstanceData result = service.findById("act-1");

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("act-1");
        assertThat(result.getActivityInstanceId()).isEqualTo("act-1");
        assertThat(result.getTaskId()).isEqualTo("task-1");
        assertThat(historicCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getActivityInstanceId()).isEqualTo("act-1");
            assertThat(call.request().getTenantId()).isEqualTo("tenant-a");
            assertThat(call.request().getProcessInstanceId()).isNull();
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(1);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
        });
    }

    @Test
    @DisplayName("Find by id returns null for missing, mismatched id, sequence flow or tenant mismatch; blank and null tenant equal")
    void givenSpecialRows_whenFindById_thenNullReturnedExceptMatchingBlankTenant() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableHistoricActivityInstance otherTenant = activity("act-1", "approve", "userTask");
        otherTenant.setTenantId("tenant-b");
        historicResponder = call -> historicPage(List.of(otherTenant), 1);
        assertThat(service.findById("act-1")).isNull();

        FlowableHistoricActivityInstance sequenceFlow = activity("act-1", "flow", "sequenceFlow");
        sequenceFlow.setTenantId("tenant-a");
        historicResponder = call -> historicPage(List.of(sequenceFlow), 1);
        assertThat(service.findById("act-1")).isNull();

        FlowableHistoricActivityInstance artificialFlow = activity("act-1", "_flow_a__b_", " ");
        artificialFlow.setTenantId("tenant-a");
        historicResponder = call -> historicPage(List.of(artificialFlow), 1);
        assertThat(service.findById("act-1")).isNull();

        FlowableHistoricActivityInstance differentId = activity("act-2", "approve", "userTask");
        differentId.setTenantId("tenant-a");
        historicResponder = call -> historicPage(List.of(differentId), 1);
        assertThat(service.findById("act-1")).isNull();

        historicResponder = call -> historicPage(List.of(), 0);
        assertThat(service.findById("act-missing")).isNull();

        when(tenantProvider.getCurrentUserTenantId()).thenReturn("");
        FlowableHistoricActivityInstance noTenant = activity("act-1", "approve", "userTask");
        noTenant.setTenantId(null);
        historicResponder = call -> historicPage(List.of(noTenant), 1);
        assertThat(service.findById("act-1")).isNotNull();
    }

    @Test
    @DisplayName("Statistics query unfinished activities by process definition in pages of 500, group counts and skip sequence flows and blanks")
    void givenMultiplePages_whenGetStatisticsByProcessId_thenGroupedCountsOrdered() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        List<FlowableHistoricActivityInstance> firstPage = new ArrayList<>(IntStream.range(0, 498)
                .mapToObj(index -> activity("id-" + index, "task-a", "userTask"))
                .toList());
        firstPage.add(activity("flow-1", "flow", "sequenceFlow"));
        firstPage.add(activity("flow-2", "_flow_a__b_", " "));
        historicResponder = call -> historicPage(List.of(), 0);
        activityResponder = call -> {
            if (call.start() == 0) {
                return activityPage(firstPage, 502);
            }
            if (call.start() == 500) {
                return activityPage(List.of(
                        activity("extra-task", "extraTask", "userTask"),
                        activity("blank-activity", " ", "userTask")), 502);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        List<ProcessActivityStatistics> result = service.getStatisticsByProcessId("invoice:1:abc");

        assertThat(result).extracting(ProcessActivityStatistics::getActivityId)
                .containsExactly("task-a", "extraTask");
        assertThat(result).extracting(ProcessActivityStatistics::getInstanceCount)
                .containsExactly(498, 1);
        assertThat(result).allSatisfy(statistics -> {
            assertThat(statistics.getFailedJobCount()).isZero();
            assertThat(statistics.getIncidents()).isEmpty();
        });
        assertThat(activityCalls).hasSize(2);
        assertThat(activityCalls).allSatisfy(call -> {
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.request().getProcessDefinitionId()).isEqualTo("invoice:1:abc");
            assertThat(call.request().getFinished()).isFalse();
            assertThat(call.request().getTenantId()).isEqualTo("tenant-a");
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
        });
        assertThat(activityCalls.get(1).start()).isEqualTo(500);
    }

    @Test
    @DisplayName("Statistics returns null on no engine, not-found and connection error; other errors propagate; empty response is empty list")
    void givenErrorsAndEmptyResponses_whenGetStatisticsByProcessId_thenExpectedHandling() {
        RemoteProcessEngineException notFound = new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find");
        doThrow(notFound).when(api).queryActivityInstances(
                any(FlowableActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThat(service.getStatisticsByProcessId("missing")).isNull();

        doThrow(new RuntimeException(new ConnectException("Connection refused")))
                .when(api).queryActivityInstances(
                        any(FlowableActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThat(service.getStatisticsByProcessId("invoice:1:abc")).isNull();

        RemoteProcessEngineException badRequest = new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad request")
                .withResponseMessage("Invalid query");
        doThrow(badRequest).when(api).queryActivityInstances(
                any(FlowableActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThatThrownBy(() -> service.getStatisticsByProcessId("invoice:1:abc")).isSameAs(badRequest);

        doReturn(ResponseEntity.ok(null)).when(api).queryActivityInstances(
                any(FlowableActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThat(service.getStatisticsByProcessId("invoice:1:abc")).isEmpty();

        doReturn(ResponseEntity.status(500).build()).when(api).queryActivityInstances(
                any(FlowableActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThat(service.getStatisticsByProcessId("invoice:1:abc")).isEmpty();

        when(engineService.getSelectedEngine()).thenReturn(null);
        assertThat(service.getStatisticsByProcessId("invoice:1:abc")).isNull();
    }

    @Test
    @DisplayName("No selected engine returns empty/zero/null without HTTP calls for all reads and tree stub is empty")
    void givenNoSelectedEngine_whenReads_thenEmptyZeroNull() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThat(service.findRunningActivities("pi-1")).isEmpty();
        assertThat(service.findFinishedActivities("pi-1")).isEmpty();
        assertThat(service.getActivityInstancesTree("pi-1")).isEmpty();
        assertThat(service.findAllHistoryActivities(new ActivityLoadContext()
                .setFirstResult(0).setMaxResults(10))).isEmpty();
        assertThat(service.getHistoryActivitiesCount(null)).isZero();
        assertThat(service.findById("act-1")).isNull();
        assertThat(service.getStatisticsByProcessId("invoice:1:abc")).isNull();
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Connection error throws EngineConnectionFailedException for list/count/detail; not-found returns empty/zero/null")
    void givenErrors_whenHistoryReads_thenExpectedHandling() {
        doThrow(new RuntimeException(new ConnectException("Connection refused")))
                .when(api).queryHistoricActivityInstances(
                        any(FlowableHistoricActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThatThrownBy(() -> service.findRunningActivities("pi-1"))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
        assertThatThrownBy(() -> service.findFinishedActivities("pi-1"))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
        assertThatThrownBy(() -> service.findAllHistoryActivities(new ActivityLoadContext()
                .setFirstResult(0).setMaxResults(10)))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
        assertThatThrownBy(() -> service.getHistoryActivitiesCount(null))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
        assertThatThrownBy(() -> service.findById("act-1"))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));

        RemoteProcessEngineException notFound = new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find");
        doThrow(notFound).when(api).queryHistoricActivityInstances(
                any(FlowableHistoricActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThat(service.findRunningActivities("pi-1")).isEmpty();
        assertThat(service.findFinishedActivities("pi-1")).isEmpty();
        assertThat(service.findAllHistoryActivities(new ActivityLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getHistoryActivitiesCount(null)).isZero();
        assertThat(service.findById("act-1")).isNull();

        RemoteProcessEngineException badRequest = new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad request")
                .withResponseMessage("Invalid query");
        doThrow(badRequest).when(api).queryHistoricActivityInstances(
                any(FlowableHistoricActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThatThrownBy(() -> service.findRunningActivities("pi-1")).isSameAs(badRequest);
        assertThatThrownBy(() -> service.findFinishedActivities("pi-1")).isSameAs(badRequest);
        assertThatThrownBy(() -> service.findAllHistoryActivities(new ActivityLoadContext()
                .setFirstResult(0).setMaxResults(1))).isSameAs(badRequest);
        assertThatThrownBy(() -> service.getHistoryActivitiesCount(null)).isSameAs(badRequest);
        assertThatThrownBy(() -> service.findById("act-1")).isSameAs(badRequest);
    }

    @Test
    @DisplayName("Non-2xx, null body and null response return empty/zero/null without throwing")
    void givenNonSuccessOrNullBody_whenHistoryReads_thenEmptyZeroNull() {
        doReturn(ResponseEntity.status(500).build()).when(api).queryHistoricActivityInstances(
                any(FlowableHistoricActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThat(service.findRunningActivities("pi-1")).isEmpty();
        assertThat(service.findAllHistoryActivities(new ActivityLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getHistoryActivitiesCount(null)).isZero();
        assertThat(service.findById("act-1")).isNull();

        doReturn(ResponseEntity.ok(null)).when(api).queryHistoricActivityInstances(
                any(FlowableHistoricActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThat(service.findRunningActivities("pi-1")).isEmpty();
        assertThat(service.findAllHistoryActivities(new ActivityLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getHistoryActivitiesCount(null)).isZero();
        assertThat(service.findById("act-1")).isNull();

        doReturn(null).when(api).queryHistoricActivityInstances(
                any(FlowableHistoricActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThat(service.findRunningActivities("pi-1")).isEmpty();
        assertThat(service.findAllHistoryActivities(new ActivityLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getHistoryActivitiesCount(null)).isZero();
        assertThat(service.findById("act-1")).isNull();
    }

    @Test
    @DisplayName("Blank process instance id returns empty activity tree without HTTP calls")
    void givenBlankProcessInstanceId_whenGetActivityInstancesTree_thenEmptyWithoutHttp() {
        assertThat(service.getActivityInstancesTree(" ")).isEmpty();
        assertThat(service.getActivityInstancesTree(null)).isEmpty();
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Ended or unknown process instance has no unfinished activity instances and returns empty tree")
    void givenNoUnfinishedActivities_whenGetActivityInstancesTree_thenEmptyTreeAndNoExtraCalls() {
        activityResponder = call -> activityPage(List.of(), 0);

        assertThat(service.getActivityInstancesTree("pi-1")).isEmpty();
        assertThat(activityCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(call.request().getFinished()).isFalse();
        });
        assertThat(executionCalls).isEmpty();
        assertThat(historicProcessCalls).isEmpty();
    }

    @Test
    @DisplayName("Sequence-flow runtime rows are excluded; only sequence flows yield empty tree without execution query")
    void givenOnlySequenceFlows_whenGetActivityInstancesTree_thenEmptyTree() {
        activityResponder = call -> activityPage(List.of(
                runtimeActivity("flow-1", "flow1", "sequenceFlow", "exec-flow-1")), 1);

        assertThat(service.getActivityInstancesTree("pi-1")).isEmpty();
        assertThat(activityCalls).hasSize(1);
        assertThat(executionCalls).isEmpty();
        assertThat(historicProcessCalls).isEmpty();
    }

    @Test
    @DisplayName("Simple running task returns root first with historic process label and child under root")
    void givenRunningTask_whenGetActivityInstancesTree_thenRootAndChildBuilt() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableHistoricProcessInstance historic = new FlowableHistoricProcessInstance();
        historic.setName("Invoice approval");
        historicProcessResponder = id -> ResponseEntity.ok(historic);
        FlowableHistoricActivityInstance task = runtimeActivity("act-1", "approve", "userTask", "exec-act-1");
        activityResponder = call -> activityPage(List.of(task), 1);
        executionResponder = call -> executionPage(List.of(
                execution("pi-1", null),
                execution("exec-act-1", "pi-1")), 2);

        List<ActivityInstanceTreeItem> tree = service.getActivityInstancesTree("pi-1");

        assertThat(tree).hasSize(2);
        ActivityInstanceTreeItem root = tree.get(0);
        assertThat(root.getParentActivityInstance()).isNull();
        assertThat(root.getActivityInstanceId()).isNull();
        assertThat(root.getActivityId()).isEqualTo("pi-1");
        assertThat(root.getActivityName()).isEqualTo("Invoice approval");
        assertThat(root.getActivityType()).isEqualTo("processDefinition");
        assertThat(root.getExecutionIds()).containsExactly("pi-1");
        assertThat(root.getTransition()).isFalse();

        ActivityInstanceTreeItem child = tree.get(1);
        assertThat(child.getParentActivityInstance()).isSameAs(root);
        assertThat(child.getActivityInstanceId()).isEqualTo("act-1");
        assertThat(child.getActivityId()).isEqualTo("approve");
        assertThat(child.getActivityName()).isEqualTo("name-act-1");
        assertThat(child.getActivityType()).isEqualTo("userTask");
        assertThat(child.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(child.getProcessDefinitionId()).isEqualTo("invoice:1:def");
        assertThat(child.getExecutionIds()).containsExactly("exec-act-1");
        assertThat(child.getTransition()).isFalse();
        assertThat(tree).filteredOn(item -> item.getParentActivityInstance() == null).containsExactly(root);

        assertThat(activityCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(call.request().getFinished()).isFalse();
            assertThat(call.request().getTenantId()).isEqualTo("tenant-a");
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
        });
        assertThat(executionCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(call.request().getTenantId()).isEqualTo("tenant-a");
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
        });
        assertThat(historicProcessCalls).containsExactly("pi-1");
    }

    @Test
    @DisplayName("Null tenant is omitted on both runtime activity and execution queries")
    void givenNoTenant_whenGetActivityInstancesTree_thenTenantOmitted() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn(null);
        activityResponder = call -> activityPage(List.of(
                runtimeActivity("act-1", "approve", "userTask", "exec-act-1")), 1);
        executionResponder = call -> executionPage(List.of(
                execution("pi-1", null), execution("exec-act-1", "pi-1")), 2);

        assertThat(service.getActivityInstancesTree("pi-1")).hasSize(2);
        assertThat(activityCalls).singleElement()
                .satisfies(call -> assertThat(call.request().getTenantId()).isNull());
        assertThat(executionCalls).singleElement()
                .satisfies(call -> assertThat(call.request().getTenantId()).isNull());
    }

    @Test
    @DisplayName("Subprocess inner activity becomes child of subprocess and DFS order puts parents before children")
    void givenSubprocessHierarchy_whenGetActivityInstancesTree_thenSubprocessChildNested() {
        FlowableHistoricActivityInstance inner = runtimeActivity("inner-id", "subUserTask", "userTask",
                "exec-inner");
        FlowableHistoricActivityInstance subProcess = runtimeActivity("sub-id", "subProcess", "subProcess",
                "exec-sub");
        FlowableHistoricActivityInstance topTask = runtimeActivity("top-id", "topTask", "userTask", "exec-top");
        activityResponder = call -> activityPage(List.of(inner, subProcess, topTask), 3);
        executionResponder = call -> executionPage(List.of(
                execution("pi-1", null),
                execution("exec-sub", "pi-1"),
                execution("exec-inner", "exec-sub"),
                execution("exec-top", "pi-1")), 4);

        List<ActivityInstanceTreeItem> tree = service.getActivityInstancesTree("pi-1");

        assertThat(tree).extracting(ActivityInstanceTreeItem::getActivityInstanceId)
                .containsExactly(null, "sub-id", "inner-id", "top-id");
        ActivityInstanceTreeItem root = tree.get(0);
        ActivityInstanceTreeItem sub = tree.get(1);
        ActivityInstanceTreeItem innerItem = tree.get(2);
        ActivityInstanceTreeItem top = tree.get(3);
        assertThat(sub.getParentActivityInstance()).isSameAs(root);
        assertThat(innerItem.getParentActivityInstance()).isSameAs(sub);
        assertThat(top.getParentActivityInstance()).isSameAs(root);
    }

    @Test
    @DisplayName("Multi-instance instances are siblings under enclosing activity and boundary event is child of host")
    void givenMultiInstanceAndBoundary_whenGetActivityInstancesTree_thenSiblingsAndBoundaryParentResolved() {
        FlowableHistoricActivityInstance sub = runtimeActivity("sub-id", "subProcess", "subProcess", "exec-sub");
        FlowableHistoricActivityInstance mi1 = runtimeActivity("mi-1", "subTask", "userTask", "exec-mi-1");
        FlowableHistoricActivityInstance mi2 = runtimeActivity("mi-2", "subTask", "userTask", "exec-mi-2");
        FlowableHistoricActivityInstance host = runtimeActivity("host-id", "hostTask", "userTask", "exec-host");
        FlowableHistoricActivityInstance boundary = runtimeActivity("boundary-id", "timeout", "boundaryEvent",
                "exec-boundary");
        FlowableHistoricActivityInstance flow = runtimeActivity("flow-id", "flow", "sequenceFlow", "exec-flow");
        activityResponder = call -> activityPage(List.of(sub, mi1, mi2, host, boundary, flow), 6);
        executionResponder = call -> executionPage(List.of(
                execution("pi-1", null),
                execution("exec-sub", "pi-1"),
                execution("exec-mi-root", "exec-sub"),
                execution("exec-mi-1", "exec-mi-root"),
                execution("exec-mi-2", "exec-mi-root"),
                execution("exec-host", "pi-1"),
                execution("exec-boundary", "exec-host")), 7);

        List<ActivityInstanceTreeItem> tree = service.getActivityInstancesTree("pi-1");

        assertThat(tree).extracting(ActivityInstanceTreeItem::getActivityInstanceId)
                .containsExactly(null, "sub-id", "mi-1", "mi-2", "host-id", "boundary-id");
        ActivityInstanceTreeItem root = tree.get(0);
        ActivityInstanceTreeItem subItem = tree.get(1);
        ActivityInstanceTreeItem mi1Item = tree.get(2);
        ActivityInstanceTreeItem mi2Item = tree.get(3);
        ActivityInstanceTreeItem hostItem = tree.get(4);
        ActivityInstanceTreeItem boundaryItem = tree.get(5);
        assertThat(subItem.getParentActivityInstance()).isSameAs(root);
        assertThat(mi1Item.getParentActivityInstance()).isSameAs(subItem);
        assertThat(mi2Item.getParentActivityInstance()).isSameAs(subItem);
        assertThat(mi1Item.getActivityId()).isEqualTo(mi2Item.getActivityId()).isEqualTo("subTask");
        assertThat(hostItem.getParentActivityInstance()).isSameAs(root);
        assertThat(boundaryItem.getParentActivityInstance()).isSameAs(hostItem);
        assertThat(tree).allSatisfy(item -> assertThat(item.getTransition()).isFalse());
    }

    @Test
    @DisplayName("Missing and cyclic execution parents fall back to root without losing items")
    void givenMissingAndCyclicParents_whenGetActivityInstancesTree_thenFallbackToRoot() {
        FlowableHistoricActivityInstance missingParent = runtimeActivity("missing", "taskA", "userTask", "exec-a");
        FlowableHistoricActivityInstance selfCycle = runtimeActivity("self", "taskB", "userTask", "exec-b");
        FlowableHistoricActivityInstance execCycle = runtimeActivity("cycle", "taskC", "userTask", "exec-c");
        activityResponder = call -> activityPage(List.of(missingParent, selfCycle, execCycle), 3);
        executionResponder = call -> executionPage(List.of(
                execution("pi-1", null),
                execution("exec-a", "exec-unknown"),
                execution("exec-b", "exec-b"),
                execution("exec-c", "exec-loop-1"),
                execution("exec-loop-1", "exec-loop-2"),
                execution("exec-loop-2", "exec-c")), 6);

        List<ActivityInstanceTreeItem> tree = service.getActivityInstancesTree("pi-1");

        assertThat(tree).hasSize(4);
        ActivityInstanceTreeItem root = tree.get(0);
        assertThat(tree.subList(1, 4)).allSatisfy(item ->
                assertThat(item.getParentActivityInstance()).isSameAs(root));
        assertThat(tree).extracting(ActivityInstanceTreeItem::getActivityInstanceId)
                .containsExactly(null, "missing", "self", "cycle");
    }

    @Test
    @DisplayName("Runtime activities and executions are read in pages of 500")
    void givenMultiplePages_whenGetActivityInstancesTree_thenBothQueriesPagedBy500() {
        List<FlowableHistoricActivityInstance> firstActivities = new ArrayList<>(rawActivities(500));
        firstActivities.set(0, runtimeActivity("flow-0", "flow", "sequenceFlow", "exec-flow-0"));
        activityResponder = call -> {
            if (call.start() == 0) {
                return activityPage(firstActivities, 501);
            }
            if (call.start() == 500) {
                return activityPage(List.of(runtimeActivity("id-500", "task-500", "userTask", "exec-id-500")),
                        501);
            }
            throw new AssertionError("Unexpected activity start " + call.start());
        };
        List<FlowableExecution> firstExecutions = new ArrayList<>(IntStream.range(0, 500)
                .mapToObj(index -> execution("exec-page-1-" + index, null))
                .toList());
        executionResponder = call -> {
            if (call.start() == 0) {
                return executionPage(firstExecutions, 501);
            }
            if (call.start() == 500) {
                return executionPage(List.of(execution("exec-page-2-0", null)), 501);
            }
            throw new AssertionError("Unexpected execution start " + call.start());
        };

        List<ActivityInstanceTreeItem> tree = service.getActivityInstancesTree("pi-1");

        assertThat(tree).hasSize(501);
        assertThat(activityCalls).hasSize(2);
        assertThat(activityCalls).allSatisfy(call -> assertThat(call.size()).isEqualTo(500));
        assertThat(activityCalls.get(0).start()).isZero();
        assertThat(activityCalls.get(1).start()).isEqualTo(500);
        assertThat(executionCalls).hasSize(2);
        assertThat(executionCalls).allSatisfy(call -> assertThat(call.size()).isEqualTo(500));
        assertThat(executionCalls.get(0).start()).isZero();
        assertThat(executionCalls.get(1).start()).isEqualTo(500);
    }

    @Test
    @DisplayName("Root label prefers name, then business key, then definition name, then definition key, then definition id")
    void givenHistoricProcessInstance_whenResolveRootLabel_thenPrecedenceApplied() {
        activityResponder = call -> activityPage(List.of(
                runtimeActivity("act-1", "approve", "userTask", "exec-act-1")), 1);
        executionResponder = call -> executionPage(List.of(
                execution("pi-1", null), execution("exec-act-1", "pi-1")), 2);

        FlowableHistoricProcessInstance historic = new FlowableHistoricProcessInstance();
        historic.setName("Name");
        historic.setBusinessKey("BK");
        historic.setProcessDefinitionName("Definition name");
        historic.setProcessDefinitionId("my:def:3:uuid");
        historicProcessResponder = id -> ResponseEntity.ok(historic);
        assertThat(service.getActivityInstancesTree("pi-1").getFirst().getActivityName()).isEqualTo("Name");

        historic.setName(" ");
        assertThat(service.getActivityInstancesTree("pi-1").getFirst().getActivityName()).isEqualTo("BK");

        historic.setBusinessKey(null);
        assertThat(service.getActivityInstancesTree("pi-1").getFirst().getActivityName())
                .isEqualTo("Definition name");

        historic.setProcessDefinitionName(" ");
        assertThat(service.getActivityInstancesTree("pi-1").getFirst().getActivityName()).isEqualTo("my:def");

        historic.setProcessDefinitionId("simpleKey");
        assertThat(service.getActivityInstancesTree("pi-1").getFirst().getActivityName()).isEqualTo("simpleKey");
    }

    @Test
    @DisplayName("Historic process instance failure or 404 falls back to activity row definition id without failing tree")
    void givenHistoricProcessFailure_whenGetActivityInstancesTree_thenFallbackLabelUsed() {
        FlowableHistoricActivityInstance row = runtimeActivity("act-1", "approve", "userTask", "exec-act-1");
        row.setProcessDefinitionId("invoice:2:def");
        activityResponder = call -> activityPage(List.of(row), 1);
        executionResponder = call -> executionPage(List.of(
                execution("pi-1", null), execution("exec-act-1", "pi-1")), 2);

        historicProcessResponder = id -> ResponseEntity.status(404).build();
        List<ActivityInstanceTreeItem> notFoundTree = service.getActivityInstancesTree("pi-1");
        assertThat(notFoundTree).hasSize(2);
        assertThat(notFoundTree.getFirst().getActivityName()).isEqualTo("invoice:2:def");

        historicProcessResponder = id -> {
            throw new RuntimeException(new ConnectException("Connection refused"));
        };
        List<ActivityInstanceTreeItem> failedTree = service.getActivityInstancesTree("pi-1");
        assertThat(failedTree).hasSize(2);
        assertThat(failedTree.getFirst().getActivityName()).isEqualTo("invoice:2:def");
    }

    @Test
    @DisplayName("Tree returns empty on no engine, 404 and non-2xx or null body; connection throws; other errors propagate")
    void givenErrorsAndEmptyResponses_whenGetActivityInstancesTree_thenExpectedHandling() {
        FlowableHistoricActivityInstance row = runtimeActivity("act-1", "approve", "userTask", "exec-act-1");

        RemoteProcessEngineException notFound = new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find");
        doThrow(notFound).when(api).queryActivityInstances(
                any(FlowableActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThat(service.getActivityInstancesTree("pi-1")).isEmpty();
        assertThat(executionCalls).isEmpty();

        doThrow(new RuntimeException(new ConnectException("Connection refused")))
                .when(api).queryActivityInstances(
                        any(FlowableActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThatThrownBy(() -> service.getActivityInstancesTree("pi-1"))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));

        RemoteProcessEngineException badRequest = new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad request")
                .withResponseMessage("Invalid query");
        doThrow(badRequest).when(api).queryActivityInstances(
                any(FlowableActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThatThrownBy(() -> service.getActivityInstancesTree("pi-1")).isSameAs(badRequest);

        doReturn(ResponseEntity.status(500).build()).when(api).queryActivityInstances(
                any(FlowableActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThat(service.getActivityInstancesTree("pi-1")).isEmpty();

        doReturn(ResponseEntity.ok(null)).when(api).queryActivityInstances(
                any(FlowableActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThat(service.getActivityInstancesTree("pi-1")).isEmpty();

        doReturn(null).when(api).queryActivityInstances(
                any(FlowableActivityInstanceQueryRequest.class), any(), any(), any(), any());
        assertThat(service.getActivityInstancesTree("pi-1")).isEmpty();

        doReturn(ResponseEntity.ok(activityPage(List.of(row), 1))).when(api).queryActivityInstances(
                any(FlowableActivityInstanceQueryRequest.class), any(), any(), any(), any());
        doThrow(notFound).when(api).queryExecutions(
                any(FlowableExecutionQueryRequest.class), any(), any(), any(), any());
        assertThat(service.getActivityInstancesTree("pi-1")).isEmpty();

        doThrow(new RuntimeException(new ConnectException("Connection refused")))
                .when(api).queryExecutions(
                        any(FlowableExecutionQueryRequest.class), any(), any(), any(), any());
        assertThatThrownBy(() -> service.getActivityInstancesTree("pi-1"))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));

        doThrow(badRequest).when(api).queryExecutions(
                any(FlowableExecutionQueryRequest.class), any(), any(), any(), any());
        assertThatThrownBy(() -> service.getActivityInstancesTree("pi-1")).isSameAs(badRequest);

        doReturn(ResponseEntity.status(500).build()).when(api).queryExecutions(
                any(FlowableExecutionQueryRequest.class), any(), any(), any(), any());
        assertThat(service.getActivityInstancesTree("pi-1")).isEmpty();

        doReturn(ResponseEntity.ok(null)).when(api).queryExecutions(
                any(FlowableExecutionQueryRequest.class), any(), any(), any(), any());
        assertThat(service.getActivityInstancesTree("pi-1")).isEmpty();

        doReturn(null).when(api).queryExecutions(
                any(FlowableExecutionQueryRequest.class), any(), any(), any(), any());
        assertThat(service.getActivityInstancesTree("pi-1")).isEmpty();
    }

    @Test
    @DisplayName("ActivityService exposes only read operations")
    void givenActivityServiceInterface_whenInspectMethods_thenOnlyReadOperationsDeclared() {
        Set<String> methods = Arrays.stream(ActivityService.class.getMethods())
                .map(Method::getName)
                .collect(Collectors.toSet());

        assertThat(methods).containsExactlyInAnyOrder(
                "findRunningActivities",
                "findFinishedActivities",
                "getActivityInstancesTree",
                "findAllHistoryActivities",
                "getHistoryActivitiesCount",
                "findById",
                "getStatisticsByProcessId");
    }

    private static FlowableDataResponse<FlowableHistoricActivityInstance> historicPage(
            List<FlowableHistoricActivityInstance> rows, long total) {
        FlowableDataResponse<FlowableHistoricActivityInstance> response = new FlowableDataResponse<>();
        response.setData(rows);
        response.setTotal(total);
        response.setSize(rows.size());
        return response;
    }

    private static FlowableDataResponse<FlowableHistoricActivityInstance> activityPage(
            List<FlowableHistoricActivityInstance> rows, long total) {
        FlowableDataResponse<FlowableHistoricActivityInstance> response = new FlowableDataResponse<>();
        response.setData(rows);
        response.setTotal(total);
        response.setSize(rows.size());
        return response;
    }

    private static FlowableDataResponse<FlowableExecution> executionPage(List<FlowableExecution> rows, long total) {
        FlowableDataResponse<FlowableExecution> response = new FlowableDataResponse<>();
        response.setData(rows);
        response.setTotal(total);
        response.setSize(rows.size());
        return response;
    }

    private static FlowableExecution execution(String id, String parentId) {
        FlowableExecution execution = new FlowableExecution();
        execution.setId(id);
        execution.setParentId(parentId);
        execution.setProcessInstanceId("pi-1");
        return execution;
    }

    private static FlowableHistoricActivityInstance runtimeActivity(String id, String activityId,
                                                                    String activityType, String executionId) {
        FlowableHistoricActivityInstance row = activity(id, activityId, activityType);
        row.setExecutionId(executionId);
        row.setProcessDefinitionId("invoice:1:def");
        return row;
    }

    private static ExecutionQueryCall executionQueryCall(InvocationOnMock invocation) {
        return new ExecutionQueryCall(invocation.getArgument(0), invocation.getArgument(1),
                invocation.getArgument(2), invocation.getArgument(3), invocation.getArgument(4));
    }

    private static List<FlowableHistoricActivityInstance> rawActivities(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> activity("id-" + index, "task-" + index, "userTask"))
                .toList();
    }

    private static List<FlowableHistoricActivityInstance> rawActivities(int count, String idPrefix) {
        return IntStream.range(0, count)
                .mapToObj(index -> activity(idPrefix + index, "task-" + index, "userTask"))
                .toList();
    }

    private static FlowableHistoricActivityInstance activity(String id, String activityId, String activityType) {
        FlowableHistoricActivityInstance row = new FlowableHistoricActivityInstance();
        row.setId(id);
        row.setActivityId(activityId);
        row.setActivityName("name-" + id);
        row.setActivityType(activityType);
        row.setProcessInstanceId("pi-1");
        row.setExecutionId("exec-" + id);
        return row;
    }

    private static HistoricQueryCall historicQueryCall(InvocationOnMock invocation) {
        return new HistoricQueryCall(invocation.getArgument(0), invocation.getArgument(1),
                invocation.getArgument(2), invocation.getArgument(3), invocation.getArgument(4));
    }

    private static ActivityQueryCall activityQueryCall(InvocationOnMock invocation) {
        return new ActivityQueryCall(invocation.getArgument(0), invocation.getArgument(1),
                invocation.getArgument(2), invocation.getArgument(3), invocation.getArgument(4));
    }

    private record HistoricQueryCall(FlowableHistoricActivityInstanceQueryRequest request, Integer start,
                                     Integer size, String sort, String order) {
    }

    private record ActivityQueryCall(FlowableActivityInstanceQueryRequest request, Integer start,
                                     Integer size, String sort, String order) {
    }

    private record ExecutionQueryCall(FlowableExecutionQueryRequest request, Integer start,
                                      Integer size, String sort, String order) {
    }
}
