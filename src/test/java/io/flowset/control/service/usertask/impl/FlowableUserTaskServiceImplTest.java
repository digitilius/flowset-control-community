/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.usertask.impl;

import feign.RequestInterceptor;
import io.flowset.control.entity.UserTaskData;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.UserTaskFilter;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableTaskMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableHistoricActivityInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricTaskInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricTaskQueryRequest;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableTask;
import io.flowset.control.restsupport.flowable.FlowableTaskQueryRequest;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.usertask.UserTaskLoadContext;
import io.jmix.core.Sort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.http.ResponseEntity;

import java.net.ConnectException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FlowableUserTaskServiceImplTest {

    private final FlowableProcessApiClient api = mock(FlowableProcessApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableTaskMapper mapper = mock(FlowableTaskMapper.class);
    private final RequestInterceptor lockAware = template -> {
    };
    private final AtomicReference<FeignClientCreationContext<?>> capturedContext = new AtomicReference<>();
    private final List<TaskQueryCall> queryCalls = new ArrayList<>();
    private final List<HistoricTaskQueryCall> historicQueryCalls = new ArrayList<>();
    private final AtomicReference<Map<String, String>> activityRequestBody = new AtomicReference<>();
    private final AtomicReference<Integer> activityStart = new AtomicReference<>();
    private final AtomicReference<Integer> activitySize = new AtomicReference<>();

    private BpmEngine engine;
    private FlowableUserTaskServiceImpl service;
    private Function<TaskQueryCall, FlowableDataResponse<FlowableTask>> queryResponder;
    private Function<HistoricTaskQueryCall, FlowableDataResponse<FlowableHistoricTaskInstance>> historicQueryResponder;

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
        when(mapper.toRuntimeTaskData(any())).thenAnswer(invocation -> {
            FlowableTask source = invocation.getArgument(0);
            if (source == null) {
                return null;
            }
            UserTaskData target = new UserTaskData();
            target.setId(source.getId());
            target.setTaskId(source.getId());
            target.setAssignee(source.getAssignee());
            return target;
        });
        when(mapper.toHistoricTaskData(any())).thenAnswer(invocation -> {
            FlowableHistoricTaskInstance source = invocation.getArgument(0);
            if (source == null) {
                return null;
            }
            UserTaskData target = new UserTaskData();
            target.setId(source.getId());
            target.setTaskId(source.getId());
            target.setAssignee(source.getAssignee());
            target.setTenantId(source.getTenantId());
            return target;
        });

        queryCalls.clear();
        historicQueryCalls.clear();
        queryResponder = call -> taskPage(List.of(), 0);
        historicQueryResponder = call -> historicTaskPage(List.of(), 0);
        when(api.queryTasks(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            TaskQueryCall call = taskQueryCall(invocation);
            queryCalls.add(call);
            return ResponseEntity.ok(queryResponder.apply(call));
        });
        when(api.queryHistoricTaskInstances(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            HistoricTaskQueryCall call = historicTaskQueryCall(invocation);
            historicQueryCalls.add(call);
            return ResponseEntity.ok(historicQueryResponder.apply(call));
        });

        service = new FlowableUserTaskServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, mapper);
    }

    @Test
    @DisplayName("Selected engine client uses Flowable decoder and lock-aware authentication")
    void givenSelectedEngine_whenCreateClient_thenFlowableDecoderAndLockAwareAuthUsed() {
        assertThat(service.getRuntimeTasksCount(null)).isZero();

        assertThat(capturedContext.get().getClientClass()).isEqualTo(FlowableProcessApiClient.class);
        assertThat(capturedContext.get().getUrl()).isEqualTo("http://localhost:8080/process-api");
        assertThat(capturedContext.get().getErrorDecoder()).isInstanceOf(FlowableFeignErrorDecoder.class);
        assertThat(capturedContext.get().getRequestInterceptor()).isSameAs(lockAware);
        assertThat(capturedContext.get().getConnectTimeout()).isNull();
        assertThat(capturedContext.get().getReadTimeout()).isNull();
    }

    @Test
    @DisplayName("No filter loads a page with explicit paging, no sort and no tenant when tenant is absent")
    void givenNoFilterAndNoTenant_whenFindRuntimeTasks_thenPageRequestedAndRowsMapped() {
        queryResponder = call -> taskPage(List.of(task("task-1", "kermit")), 1);

        List<UserTaskData> result = service.findRuntimeTasks(new UserTaskLoadContext()
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).extracting(UserTaskData::getId).containsExactly("task-1");
        assertThat(queryCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(10);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
            FlowableTaskQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isNull();
            assertThat(request.getProcessDefinitionKey()).isNull();
            assertThat(request.getTaskDefinitionKeyLike()).isNull();
            assertThat(request.getNameLike()).isNull();
            assertThat(request.getAssigneeLike()).isNull();
            assertThat(request.getUnassigned()).isNull();
            assertThat(request.getActive()).isNull();
            assertThat(request.getCreatedAfter()).isNull();
            assertThat(request.getCreatedBefore()).isNull();
            assertThat(request.getTenantId()).isNull();
            assertThat(request.getTaskId()).isNull();
        });
    }

    @Test
    @DisplayName("Supported runtime filters, ISO UTC dates and tenant are sent in the query request")
    void givenSupportedFilter_whenFindRuntimeTasksAndCount_thenQueryRequestPopulated() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        UserTaskFilter filter = new UserTaskFilter();
        filter.setProcessInstanceId("pi-1");
        filter.setProcessDefinitionKey("invoice");
        filter.setTaskKeyLike("approve");
        filter.setTaskNameLike("Approve");
        filter.setAssigneeLike("ker");
        filter.setUnassigned(true);
        filter.setActive(true);
        filter.setCreatedAfter(OffsetDateTime.of(2024, 1, 1, 10, 0, 0, 0, ZoneOffset.UTC));
        filter.setCreatedBefore(OffsetDateTime.of(2024, 2, 1, 11, 30, 0, 0, ZoneOffset.ofHours(2)));
        queryResponder = call -> taskPage(List.of(task("task-1", "kermit")), 1);

        List<UserTaskData> result = service.findRuntimeTasks(new UserTaskLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getRuntimeTasksCount(filter);

        assertThat(result).hasSize(1);
        assertThat(count).isEqualTo(1);
        assertThat(queryCalls).hasSize(2);
        assertThat(queryCalls).allSatisfy(call -> {
            FlowableTaskQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(request.getProcessDefinitionKey()).isEqualTo("invoice");
            assertThat(request.getTaskDefinitionKeyLike()).isEqualTo("%approve%");
            assertThat(request.getNameLike()).isEqualTo("%Approve%");
            assertThat(request.getAssigneeLike()).isEqualTo("%ker%");
            assertThat(request.getUnassigned()).isTrue();
            assertThat(request.getActive()).isTrue();
            assertThat(request.getCreatedAfter()).isEqualTo("2024-01-01T10:00:00Z");
            assertThat(request.getCreatedBefore()).isEqualTo("2024-02-01T09:30:00Z");
            assertThat(request.getTenantId()).isEqualTo("tenant-a");
        });
    }

    @Test
    @DisplayName("assigned=false sends unassigned=true and never sends unassigned=false")
    void givenAssignedFalse_whenFindRuntimeTasks_thenUnassignedTrueSent() {
        UserTaskFilter filter = new UserTaskFilter();
        filter.setAssigned(false);
        queryResponder = call -> taskPage(List.of(), 0);

        service.findRuntimeTasks(new UserTaskLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(queryCalls).singleElement().satisfies(call -> {
            assertThat(call.size()).isEqualTo(10);
            assertThat(call.request().getUnassigned()).isTrue();
            assertThat(call.request().getActive()).isNull();
        });
    }

    @Test
    @DisplayName("suspended=true wins over active and sends active=false; active=false sends active=false")
    void givenSuspendedAndActiveFilters_whenFindRuntimeTasks_thenActiveFlagDerivedWithSuspendedPrecedence() {
        UserTaskFilter suspended = new UserTaskFilter();
        suspended.setSuspended(true);
        suspended.setActive(true);
        UserTaskFilter inactive = new UserTaskFilter();
        inactive.setActive(false);

        service.findRuntimeTasks(new UserTaskLoadContext().setFilter(suspended)
                .setFirstResult(0).setMaxResults(1));
        service.findRuntimeTasks(new UserTaskLoadContext().setFilter(inactive)
                .setFirstResult(0).setMaxResults(1));

        assertThat(queryCalls).hasSize(2);
        assertThat(queryCalls.get(0).request().getActive()).isFalse();
        assertThat(queryCalls.get(1).request().getActive()).isFalse();
    }

    @Test
    @DisplayName("Blank text filters are omitted without failure")
    void givenBlankTextFilters_whenFindRuntimeTasks_thenOptionalFieldsOmitted() {
        UserTaskFilter filter = new UserTaskFilter();
        filter.setProcessInstanceId(" ");
        filter.setProcessDefinitionKey("");
        filter.setTaskKeyLike("  ");
        filter.setTaskNameLike("");
        filter.setAssigneeLike(" ");
        filter.setActivityInstanceId("");
        filter.setAssigned(null);
        filter.setUnassigned(null);

        service.findRuntimeTasks(new UserTaskLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(1));

        assertThat(queryCalls).singleElement().satisfies(call -> {
            FlowableTaskQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isNull();
            assertThat(request.getProcessDefinitionKey()).isNull();
            assertThat(request.getTaskDefinitionKeyLike()).isNull();
            assertThat(request.getNameLike()).isNull();
            assertThat(request.getAssigneeLike()).isNull();
            assertThat(request.getUnassigned()).isNull();
            assertThat(request.getActive()).isNull();
            assertThat(request.getTaskId()).isNull();
            assertThat(request.getTenantId()).isNull();
        });
    }

    @Test
    @DisplayName("activityInstanceId with a task id restricts the runtime query to that task and combines with processInstanceId")
    void givenActivityInstanceWithTask_whenFindRuntimeTasksAndCount_thenTaskQueryRestrictedByTaskAndProcessInstance()
            throws Exception {
        stubActivityResponse(List.of(activity("act-1", "task-9")));
        UserTaskFilter filter = new UserTaskFilter();
        filter.setActivityInstanceId("act-1");
        filter.setProcessInstanceId("pi-1");
        queryResponder = call -> taskPage(List.of(task("task-9", "kermit")), 1);

        List<UserTaskData> result = service.findRuntimeTasks(new UserTaskLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getRuntimeTasksCount(filter);

        assertThat(result).extracting(UserTaskData::getId).containsExactly("task-9");
        assertThat(count).isEqualTo(1);
        assertThat(activityRequestBody.get()).containsEntry("activityInstanceId", "act-1");
        assertThat(activityStart.get()).isZero();
        assertThat(activitySize.get()).isEqualTo(1);
        assertThat(queryCalls).hasSize(2);
        assertThat(queryCalls).allSatisfy(call -> {
            assertThat(call.request().getTaskId()).isEqualTo("task-9");
            assertThat(call.request().getProcessInstanceId()).isEqualTo("pi-1");
        });
        verify(api, org.mockito.Mockito.times(2))
                .queryHistoricActivityInstances(any(), any(), any());
    }

    @Test
    @DisplayName("activityInstanceId without a task id returns empty list and zero count without querying tasks")
    void givenActivityInstanceWithoutTask_whenFindRuntimeTasksAndCount_thenEmptyZeroAndNoTaskQuery() {
        stubActivityResponse(List.of(activity("act-1", null)));
        UserTaskFilter filter = new UserTaskFilter();
        filter.setActivityInstanceId("act-1");

        assertThat(service.findRuntimeTasks(new UserTaskLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10))).isEmpty();
        assertThat(service.getRuntimeTasksCount(filter)).isZero();

        assertThat(queryCalls).isEmpty();
    }

    @Test
    @DisplayName("activityInstanceId that is not found returns empty list and zero count without querying tasks")
    void givenActivityInstanceNotFound_whenFindRuntimeTasksAndCount_thenEmptyZeroAndNoTaskQuery() {
        stubActivityResponse(List.of());
        UserTaskFilter filter = new UserTaskFilter();
        filter.setActivityInstanceId("act-missing");

        assertThat(service.findRuntimeTasks(new UserTaskLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10))).isEmpty();
        assertThat(service.getRuntimeTasksCount(filter)).isZero();

        assertThat(queryCalls).isEmpty();
    }

    @Test
    @DisplayName("Not-found error from activity query returns empty list and zero count without querying tasks")
    void givenActivityQueryNotFoundError_whenFindRuntimeTasksAndCount_thenEmptyZeroAndNoTaskQuery() {
        RemoteProcessEngineException notFound = new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find an activity instance");
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenThrow(notFound);
        UserTaskFilter filter = new UserTaskFilter();
        filter.setActivityInstanceId("act-missing");

        assertThat(service.findRuntimeTasks(new UserTaskLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10))).isEmpty();
        assertThat(service.getRuntimeTasksCount(filter)).isZero();

        assertThat(queryCalls).isEmpty();
    }

    @Test
    @DisplayName("assigned=true loads all pages with requested sort, filters assigned rows and pages client-side; count is filtered size")
    void givenAssignedTrue_whenFindRuntimeTasksAndCount_thenAllPagesLoadedFilteredAndPagedClientSide() {
        UserTaskFilter filter = new UserTaskFilter();
        filter.setAssigned(true);
        List<FlowableTask> rows = List.of(
                task("task-0", "kermit"),
                task("task-1", null),
                task("task-2", "fozzie"));
        queryResponder = call -> taskPage(rows, rows.size());

        List<UserTaskData> result = service.findRuntimeTasks(new UserTaskLoadContext()
                .setFilter(filter)
                .setFirstResult(1)
                .setMaxResults(1)
                .setSort(Sort.by(Sort.Direction.DESC, "createTime")));
        long count = service.getRuntimeTasksCount(filter);

        assertThat(result).extracting(UserTaskData::getId).containsExactly("task-2");
        assertThat(count).isEqualTo(2);
        assertThat(queryCalls).hasSize(2);
        assertThat(queryCalls.get(0).start()).isZero();
        assertThat(queryCalls.get(0).size()).isEqualTo(500);
        assertThat(queryCalls.get(0).sort()).isEqualTo("createTime");
        assertThat(queryCalls.get(0).order()).isEqualTo("desc");
        assertThat(queryCalls.get(0).request().getUnassigned()).isNull();
        assertThat(queryCalls.get(1).start()).isZero();
        assertThat(queryCalls.get(1).size()).isEqualTo(500);
        assertThat(queryCalls.get(1).sort()).isNull();
        assertThat(queryCalls.get(1).order()).isNull();
    }

    @Test
    @DisplayName("assigned=true with assigneeLike skips client-side filtering and uses normal paging")
    void givenAssignedTrueAndAssigneeLike_whenFindRuntimeTasks_thenNormalServerPagingUsed() {
        UserTaskFilter filter = new UserTaskFilter();
        filter.setAssigned(true);
        filter.setAssigneeLike("ker");
        queryResponder = call -> taskPage(List.of(task("task-1", "kermit")), 1);

        List<UserTaskData> result = service.findRuntimeTasks(new UserTaskLoadContext()
                .setFilter(filter)
                .setFirstResult(2)
                .setMaxResults(5));

        assertThat(result).extracting(UserTaskData::getId).containsExactly("task-1");
        assertThat(queryCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isEqualTo(2);
            assertThat(call.size()).isEqualTo(5);
            assertThat(call.request().getAssigneeLike()).isEqualTo("%ker%");
            assertThat(call.request().getUnassigned()).isNull();
        });
    }

    @Test
    @DisplayName("Runtime grid columns, id and taskId map to Flowable sort fields and unsupported sort is omitted")
    void givenSorts_whenFindRuntimeTasks_thenSupportedMappedAndUnsupportedLeftUnset() {
        Map<String, String> expected = new java.util.LinkedHashMap<>();
        expected.put("taskId", "id");
        expected.put("id", "id");
        expected.put("name", "name");
        expected.put("createTime", "createTime");
        expected.put("dueDate", "dueDate");
        expected.put("assignee", "assignee");
        expected.put("processInstanceId", "processInstanceId");
        expected.put("taskDefinitionKey", null);
        expected.put("processDefinitionId", null);

        expected.forEach((property, flowableField) -> {
            queryCalls.clear();
            service.findRuntimeTasks(new UserTaskLoadContext()
                    .setFirstResult(0)
                    .setMaxResults(5)
                    .setSort(Sort.by(Sort.Direction.DESC, property)));

            assertThat(queryCalls).hasSize(1);
            TaskQueryCall call = queryCalls.getFirst();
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
    @DisplayName("A single null paging value loads all pages with size 500")
    void givenPartialPaging_whenFindRuntimeTasks_thenAllPagesLoadedWithSize500() {
        queryResponder = call -> {
            if (call.start() == 0) {
                return taskPage(tasks(500), 501);
            }
            if (call.start() == 500) {
                return taskPage(List.of(task("id-500", null)), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        List<UserTaskData> result = service.findRuntimeTasks(new UserTaskLoadContext().setFirstResult(2));

        assertThat(result).hasSize(501);
        assertThat(queryCalls).hasSize(2);
        assertThat(queryCalls).allSatisfy(call -> assertThat(call.size()).isEqualTo(500));
        assertThat(queryCalls.get(1).start()).isEqualTo(500);
    }

    @Test
    @DisplayName("Runtime count uses a one-row page without sort and returns the response total")
    void givenFilter_whenGetRuntimeTasksCount_thenOneRowPageNoSortAndTotalReturned() {
        UserTaskFilter filter = new UserTaskFilter();
        filter.setProcessInstanceId("pi-1");
        queryResponder = call -> taskPage(List.of(), 37);

        assertThat(service.getRuntimeTasksCount(filter)).isEqualTo(37);
        assertThat(queryCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(1);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
            assertThat(call.request().getProcessInstanceId()).isEqualTo("pi-1");
        });
    }

    @Test
    @DisplayName("Connection error on runtime reads throws EngineConnectionFailedException with -1 status")
    void givenConnectionError_whenFindRuntimeTasksAndCount_thenEngineConnectionFailedExceptionThrown() {
        RuntimeException connectionFailure = new RuntimeException(new ConnectException("Connection refused"));
        queryResponder = call -> {
            throw connectionFailure;
        };

        assertThatThrownBy(() -> service.findRuntimeTasks(new UserTaskLoadContext()
                .setFirstResult(0)
                .setMaxResults(10)))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
        assertThatThrownBy(() -> service.getRuntimeTasksCount(null))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    @Test
    @DisplayName("No selected engine returns empty list and zero count without HTTP calls; history stubs are empty/null")
    void givenNoSelectedEngine_whenReads_thenEmptyZeroAndStubs() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThat(service.findRuntimeTasks(new UserTaskLoadContext())).isEmpty();
        assertThat(service.getRuntimeTasksCount(null)).isZero();
        assertThat(service.findHistoricTasks(new UserTaskLoadContext())).isEmpty();
        assertThat(service.getHistoryTasksCount(null)).isZero();
        assertThat(service.findTaskById("task-1")).isNull();
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Non-2xx and null body on runtime reads return empty and zero without throwing")
    void givenNonSuccessOrNullBody_whenRuntimeReads_thenEmptyZeroReturned() {
        when(api.queryTasks(any(), any(), any(), any(), any()))
                .thenReturn(ResponseEntity.status(500).build());
        assertThat(service.findRuntimeTasks(new UserTaskLoadContext()
                .setFirstResult(0)
                .setMaxResults(1))).isEmpty();
        assertThat(service.getRuntimeTasksCount(null)).isZero();

        when(api.queryTasks(any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> ResponseEntity.ok(null));
        assertThat(service.findRuntimeTasks(new UserTaskLoadContext()
                .setFirstResult(0)
                .setMaxResults(1))).isEmpty();
        assertThat(service.getRuntimeTasksCount(null)).isZero();

        when(api.queryTasks(any(), any(), any(), any(), any())).thenReturn(null);
        assertThat(service.findRuntimeTasks(new UserTaskLoadContext()
                .setFirstResult(0)
                .setMaxResults(1))).isEmpty();
        assertThat(service.getRuntimeTasksCount(null)).isZero();
    }

    @Test
    @DisplayName("Non-connection remote errors propagate unchanged")
    void givenRemoteBadRequest_whenRuntimeReads_thenExceptionPropagated() {
        RemoteProcessEngineException failure = new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad request")
                .withResponseMessage("Invalid query");
        queryResponder = call -> {
            throw failure;
        };

        assertThatThrownBy(() -> service.findRuntimeTasks(new UserTaskLoadContext()
                .setFirstResult(0)
                .setMaxResults(1))).isSameAs(failure);
        assertThatThrownBy(() -> service.getRuntimeTasksCount(null)).isSameAs(failure);
    }

    @Test
    @DisplayName("Supported history filters, ISO UTC dates and tenant are sent in the historic query request")
    void givenSupportedFilter_whenFindHistoricTasksAndCount_thenHistoricQueryRequestPopulated() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        UserTaskFilter filter = new UserTaskFilter();
        filter.setProcessInstanceId("pi-1");
        filter.setProcessDefinitionKey("invoice");
        filter.setTaskKeyLike("approve");
        filter.setTaskNameLike("Approve");
        filter.setAssigneeLike("ker");
        filter.setCreatedAfter(OffsetDateTime.of(2024, 1, 1, 10, 0, 0, 0, ZoneOffset.UTC));
        filter.setCreatedBefore(OffsetDateTime.of(2024, 2, 1, 11, 30, 0, 0, ZoneOffset.ofHours(2)));
        filter.setAssigned(true);
        filter.setUnassigned(true);
        filter.setActive(true);
        filter.setSuspended(true);
        historicQueryResponder = call -> historicTaskPage(List.of(historicTask("task-1", "kermit")), 1);

        List<UserTaskData> result = service.findHistoricTasks(new UserTaskLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getHistoryTasksCount(filter);

        assertThat(result).extracting(UserTaskData::getId).containsExactly("task-1");
        assertThat(count).isEqualTo(1);
        assertThat(historicQueryCalls).hasSize(2);
        assertThat(historicQueryCalls).allSatisfy(call -> {
            FlowableHistoricTaskQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(request.getProcessDefinitionKey()).isEqualTo("invoice");
            assertThat(request.getTaskDefinitionKeyLike()).isEqualTo("%approve%");
            assertThat(request.getTaskNameLike()).isEqualTo("%Approve%");
            assertThat(request.getTaskAssigneeLike()).isEqualTo("%ker%");
            assertThat(request.getTaskCreatedAfter()).isEqualTo("2024-01-01T10:00:00Z");
            assertThat(request.getTaskCreatedBefore()).isEqualTo("2024-02-01T09:30:00Z");
            assertThat(request.getTenantId()).isEqualTo("tenant-a");
            assertThat(request.getTaskId()).isNull();
        });
        assertThat(historicQueryCalls.get(0).start()).isZero();
        assertThat(historicQueryCalls.get(0).size()).isEqualTo(10);
        assertThat(historicQueryCalls.get(0).sort()).isNull();
        assertThat(historicQueryCalls.get(0).order()).isNull();
        assertThat(historicQueryCalls.get(1).start()).isZero();
        assertThat(historicQueryCalls.get(1).size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Blank history text filters are omitted and tenant is not sent when absent")
    void givenBlankHistoryFiltersAndNoTenant_whenFindHistoricTasks_thenOptionalFieldsOmitted() {
        UserTaskFilter filter = new UserTaskFilter();
        filter.setProcessInstanceId(" ");
        filter.setProcessDefinitionKey("");
        filter.setTaskKeyLike("  ");
        filter.setTaskNameLike(" ");
        filter.setAssigneeLike("");
        filter.setActivityInstanceId("");

        service.findHistoricTasks(new UserTaskLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(1));

        assertThat(historicQueryCalls).singleElement().satisfies(call -> {
            FlowableHistoricTaskQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isNull();
            assertThat(request.getProcessDefinitionKey()).isNull();
            assertThat(request.getTaskDefinitionKeyLike()).isNull();
            assertThat(request.getTaskNameLike()).isNull();
            assertThat(request.getTaskAssigneeLike()).isNull();
            assertThat(request.getTaskCreatedAfter()).isNull();
            assertThat(request.getTaskCreatedBefore()).isNull();
            assertThat(request.getTaskId()).isNull();
            assertThat(request.getTenantId()).isNull();
        });
    }

    @Test
    @DisplayName("History activityInstanceId resolves task id and restricts historic query; missing activity returns empty/zero")
    void givenActivityInstanceFilter_whenFindHistoricTasksAndCount_thenResolvedTaskRestrictsQueryOrReturnsEmptyZero()
            throws Exception {
        stubActivityResponse(List.of(activity("act-1", "task-9")));
        UserTaskFilter filter = new UserTaskFilter();
        filter.setActivityInstanceId("act-1");
        filter.setProcessInstanceId("pi-1");
        historicQueryResponder = call -> historicTaskPage(List.of(historicTask("task-9", "kermit")), 1);

        List<UserTaskData> result = service.findHistoricTasks(new UserTaskLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getHistoryTasksCount(filter);

        assertThat(result).extracting(UserTaskData::getId).containsExactly("task-9");
        assertThat(count).isEqualTo(1);
        assertThat(historicQueryCalls).hasSize(2);
        assertThat(historicQueryCalls).allSatisfy(call -> {
            assertThat(call.request().getTaskId()).isEqualTo("task-9");
            assertThat(call.request().getProcessInstanceId()).isEqualTo("pi-1");
        });
        verify(api, org.mockito.Mockito.times(2)).queryHistoricActivityInstances(any(), any(), any());

        historicQueryCalls.clear();
        stubActivityResponse(List.of(activity("act-1", null)));
        assertThat(service.findHistoricTasks(new UserTaskLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).isEmpty();
        assertThat(service.getHistoryTasksCount(filter)).isZero();
        assertThat(historicQueryCalls).isEmpty();

        RemoteProcessEngineException notFound = new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find an activity instance");
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenThrow(notFound);
        assertThat(service.findHistoricTasks(new UserTaskLoadContext()
                .setFilter(filter).setFirstResult(0).setMaxResults(10))).isEmpty();
        assertThat(service.getHistoryTasksCount(filter)).isZero();
        assertThat(historicQueryCalls).isEmpty();
    }

    @Test
    @DisplayName("History grid columns map to Flowable sort fields and unsupported sort is left unset")
    void givenSorts_whenFindHistoricTasks_thenSupportedMappedAndUnsupportedLeftUnset() {
        Map<String, String> expected = new java.util.LinkedHashMap<>();
        expected.put("taskId", "taskInstanceId");
        expected.put("id", "taskInstanceId");
        expected.put("name", "name");
        expected.put("assignee", "assignee");
        expected.put("startTime", "startTime");
        expected.put("endTime", "endTime");
        expected.put("dueDate", "dueDate");
        expected.put("createTime", "startTime");
        expected.put("taskDefinitionKey", "taskDefinitionKey");
        expected.put("duration", "duration");
        expected.put("processDefinitionKey", null);

        expected.forEach((property, flowableField) -> {
            historicQueryCalls.clear();
            service.findHistoricTasks(new UserTaskLoadContext()
                    .setFirstResult(0)
                    .setMaxResults(5)
                    .setSort(Sort.by(Sort.Direction.DESC, property)));

            assertThat(historicQueryCalls).hasSize(1);
            HistoricTaskQueryCall call = historicQueryCalls.getFirst();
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
    @DisplayName("A single null history paging value loads all pages with size 500")
    void givenPartialPaging_whenFindHistoricTasks_thenAllPagesLoadedWithSize500() {
        historicQueryResponder = call -> {
            if (call.start() == 0) {
                return historicTaskPage(historicTasks(500), 501);
            }
            if (call.start() == 500) {
                return historicTaskPage(List.of(historicTask("id-500", null)), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        List<UserTaskData> result = service.findHistoricTasks(new UserTaskLoadContext().setFirstResult(2));

        assertThat(result).hasSize(501);
        assertThat(historicQueryCalls).hasSize(2);
        assertThat(historicQueryCalls).allSatisfy(call -> assertThat(call.size()).isEqualTo(500));
        assertThat(historicQueryCalls.get(1).start()).isEqualTo(500);
    }

    @Test
    @DisplayName("History connection errors throw EngineConnectionFailedException; non-2xx and null body return empty/zero")
    void givenHistoryErrors_whenFindHistoricTasksAndCount_thenExpectedHandling() {
        RuntimeException connectionFailure = new RuntimeException(new ConnectException("Connection refused"));
        historicQueryResponder = call -> {
            throw connectionFailure;
        };

        assertThatThrownBy(() -> service.findHistoricTasks(new UserTaskLoadContext()
                .setFirstResult(0)
                .setMaxResults(10)))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
        assertThatThrownBy(() -> service.getHistoryTasksCount(null))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));

        org.mockito.Mockito.doReturn(ResponseEntity.status(500).build())
                .when(api).queryHistoricTaskInstances(any(), any(), any(), any(), any());
        assertThat(service.findHistoricTasks(new UserTaskLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getHistoryTasksCount(null)).isZero();

        org.mockito.Mockito.doAnswer(invocation -> ResponseEntity.ok(null))
                .when(api).queryHistoricTaskInstances(any(), any(), any(), any(), any());
        assertThat(service.findHistoricTasks(new UserTaskLoadContext()
                .setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getHistoryTasksCount(null)).isZero();

        RemoteProcessEngineException failure = new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad request")
                .withResponseMessage("Invalid query");
        org.mockito.Mockito.doThrow(failure)
                .when(api).queryHistoricTaskInstances(any(), any(), any(), any(), any());
        assertThatThrownBy(() -> service.findHistoricTasks(new UserTaskLoadContext()
                .setFirstResult(0).setMaxResults(1))).isSameAs(failure);
        assertThatThrownBy(() -> service.getHistoryTasksCount(null)).isSameAs(failure);
    }

    @Test
    @DisplayName("Running historic task detail gets suspended flag from runtime task")
    void givenRunningHistoricTask_whenFindTaskById_thenRuntimeSuspendedFlagApplied() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableHistoricTaskInstance row = historicTask("task-1", "kermit");
        row.setTenantId("tenant-a");
        row.setEndTime(null);
        when(api.getHistoricTaskInstance("task-1")).thenReturn(ResponseEntity.ok(row));
        FlowableTask runtime = task("task-1", "kermit");
        runtime.setSuspended(true);
        when(api.getTask("task-1")).thenReturn(ResponseEntity.ok(runtime));

        UserTaskData result = service.findTaskById("task-1");

        assertThat(result).isNotNull();
        assertThat(result.getSuspended()).isTrue();
        verify(api).getTask("task-1");
    }

    @Test
    @DisplayName("Running historic task detail maps false suspended flag from runtime task")
    void givenRunningHistoricTaskWithUnsuspendedRuntime_whenFindTaskById_thenFalseSuspendedFlagApplied() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableHistoricTaskInstance row = historicTask("task-1", "kermit");
        row.setTenantId("tenant-a");
        when(api.getHistoricTaskInstance("task-1")).thenReturn(ResponseEntity.ok(row));
        FlowableTask runtime = task("task-1", "kermit");
        runtime.setSuspended(false);
        when(api.getTask("task-1")).thenReturn(ResponseEntity.ok(runtime));

        UserTaskData result = service.findTaskById("task-1");

        assertThat(result).isNotNull();
        assertThat(result.getSuspended()).isFalse();
        verify(api).getTask("task-1");
    }

    @Test
    @DisplayName("Running historic task detail returns task with null suspended when runtime task is not found")
    void givenRunningHistoricTaskAndRuntimeNotFound_whenFindTaskById_thenTaskReturnedWithNullSuspended() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableHistoricTaskInstance row = historicTask("task-1", "kermit");
        row.setTenantId("tenant-a");
        when(api.getHistoricTaskInstance("task-1")).thenReturn(ResponseEntity.ok(row));
        when(api.getTask("task-1")).thenThrow(new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a task with id 'task-1'."));

        UserTaskData result = service.findTaskById("task-1");

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("task-1");
        assertThat(result.getSuspended()).isNull();
    }

    @Test
    @DisplayName("Completed historic task detail makes no runtime call and keeps suspended null")
    void givenCompletedHistoricTask_whenFindTaskById_thenNoRuntimeCallAndSuspendedNull() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableHistoricTaskInstance row = historicTask("task-1", "kermit");
        row.setTenantId("tenant-a");
        row.setEndTime("2024-01-02T10:00:00Z");
        when(api.getHistoricTaskInstance("task-1")).thenReturn(ResponseEntity.ok(row));

        UserTaskData result = service.findTaskById("task-1");

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("task-1");
        assertThat(result.getSuspended()).isNull();
        verify(api, org.mockito.Mockito.never()).getTask(any());
    }

    @Test
    @DisplayName("Task detail treats blank and null tenants as equal and rejects tenant mismatch")
    void givenTenantVariants_whenFindTaskById_thenNullAndBlankEqualAndMismatchReturnsNull() {
        FlowableHistoricTaskInstance row = historicTask("task-1", "kermit");
        row.setTenantId(null);
        row.setEndTime("2024-01-02T10:00:00Z");
        when(api.getHistoricTaskInstance("task-1")).thenReturn(ResponseEntity.ok(row));
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("");
        assertThat(service.findTaskById("task-1")).isNotNull();

        when(tenantProvider.getCurrentUserTenantId()).thenReturn(null);
        row.setTenantId("");
        assertThat(service.findTaskById("task-1")).isNotNull();

        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        row.setTenantId("tenant-b");
        assertThat(service.findTaskById("task-1")).isNull();
    }

    @Test
    @DisplayName("Task detail returns task of any tenant when current user tenant is null")
    void givenNullCurrentUserTenant_whenFindTaskById_thenTaskReturnedRegardlessOfTenant() {
        FlowableHistoricTaskInstance row = historicTask("task-1", "kermit");
        row.setTenantId("tenant-a");
        row.setEndTime("2024-01-02T10:00:00Z");
        when(api.getHistoricTaskInstance("task-1")).thenReturn(ResponseEntity.ok(row));
        when(tenantProvider.getCurrentUserTenantId()).thenReturn(null);

        UserTaskData result = service.findTaskById("task-1");

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("task-1");
    }

    @Test
    @DisplayName("Task detail returns null for not found, non-2xx, null body and throws on connection error")
    void givenTaskDetailErrors_whenFindTaskById_thenNotFoundAndErrorsHandled() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");

        RemoteProcessEngineException notFound = new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a task with id 'missing'.");
        when(api.getHistoricTaskInstance("missing")).thenThrow(notFound);
        assertThat(service.findTaskById("missing")).isNull();

        when(api.getHistoricTaskInstance("non-2xx")).thenReturn(ResponseEntity.status(500).build());
        assertThat(service.findTaskById("non-2xx")).isNull();

        when(api.getHistoricTaskInstance("null-body")).thenAnswer(invocation -> ResponseEntity.ok(null));
        assertThat(service.findTaskById("null-body")).isNull();

        when(api.getHistoricTaskInstance("connection")).thenThrow(
                new RuntimeException(new ConnectException("Connection refused")));
        assertThatThrownBy(() -> service.findTaskById("connection"))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    @Test
    @DisplayName("All write methods fail fast until phase 4 without HTTP calls")
    void givenWriteMethods_whenInvoked_thenUnsupportedOperationExceptionWithPhase4AndNoHttp() {
        assertThatThrownBy(() -> service.setAssignee("task-1", "kermit"))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        assertThatThrownBy(() -> service.completeTaskById("task-1", List.of()))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        verifyNoInteractions(api, engineService, feignClientProvider, tenantProvider);
    }

    private void stubActivityResponse(List<FlowableHistoricActivityInstance> rows) {
        when(api.queryHistoricActivityInstances(any(), any(), any())).thenAnswer(invocation -> {
            activityRequestBody.set(invocation.getArgument(0));
            activityStart.set(invocation.getArgument(1));
            activitySize.set(invocation.getArgument(2));
            return ResponseEntity.ok(activityPage(rows));
        });
    }

    private static FlowableDataResponse<FlowableHistoricTaskInstance> historicTaskPage(
            List<FlowableHistoricTaskInstance> rows, long total) {
        FlowableDataResponse<FlowableHistoricTaskInstance> response = new FlowableDataResponse<>();
        response.setData(rows);
        response.setTotal(total);
        response.setSize(rows.size());
        return response;
    }

    private static List<FlowableHistoricTaskInstance> historicTasks(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> historicTask("id-" + index, null))
                .toList();
    }

    private static FlowableHistoricTaskInstance historicTask(String id, String assignee) {
        FlowableHistoricTaskInstance task = new FlowableHistoricTaskInstance();
        task.setId(id);
        task.setAssignee(assignee);
        return task;
    }

    private static FlowableDataResponse<FlowableTask> taskPage(List<FlowableTask> rows, long total) {
        FlowableDataResponse<FlowableTask> response = new FlowableDataResponse<>();
        response.setData(rows);
        response.setTotal(total);
        response.setSize(rows.size());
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

    private static List<FlowableTask> tasks(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> task("id-" + index, null))
                .toList();
    }

    private static FlowableTask task(String id, String assignee) {
        FlowableTask task = new FlowableTask();
        task.setId(id);
        task.setAssignee(assignee);
        return task;
    }

    private static FlowableHistoricActivityInstance activity(String id, String taskId) {
        FlowableHistoricActivityInstance activity = new FlowableHistoricActivityInstance();
        activity.setId(id);
        activity.setTaskId(taskId);
        return activity;
    }

    private static TaskQueryCall taskQueryCall(InvocationOnMock invocation) {
        return new TaskQueryCall(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2),
                invocation.getArgument(3), invocation.getArgument(4));
    }

    private static HistoricTaskQueryCall historicTaskQueryCall(InvocationOnMock invocation) {
        return new HistoricTaskQueryCall(invocation.getArgument(0), invocation.getArgument(1),
                invocation.getArgument(2), invocation.getArgument(3), invocation.getArgument(4));
    }

    private record TaskQueryCall(FlowableTaskQueryRequest request, Integer start, Integer size,
                                 String sort, String order) {
    }

    private record HistoricTaskQueryCall(FlowableHistoricTaskQueryRequest request, Integer start, Integer size,
                                         String sort, String order) {
    }
}
