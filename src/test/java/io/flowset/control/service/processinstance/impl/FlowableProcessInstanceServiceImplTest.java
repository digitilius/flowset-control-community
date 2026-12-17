/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.processinstance.impl;

import feign.RequestInterceptor;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.ProcessInstanceFilter;
import io.flowset.control.entity.processinstance.ProcessInstanceState;
import io.flowset.control.entity.processinstance.RuntimeProcessInstanceData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableProcessInstanceMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableJobResponse;
import io.flowset.control.restsupport.flowable.FlowableManagementApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableProcessInstanceQueryRequest;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.processinstance.ProcessInstanceLoadContext;
import io.jmix.core.Sort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

import java.net.ConnectException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FlowableProcessInstanceServiceImplTest {

    private final FlowableProcessApiClient api = mock(FlowableProcessApiClient.class);
    private final FlowableManagementApiClient managementApi = mock(FlowableManagementApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableProcessInstanceMapper mapper = mock(FlowableProcessInstanceMapper.class);
    private final RequestInterceptor lockAware = template -> {
    };
    private final AtomicReference<FeignClientCreationContext<?>> capturedContext = new AtomicReference<>();
    private final List<QueryCall> queryCalls = new ArrayList<>();

    private BpmEngine engine;
    private FlowableProcessInstanceServiceImpl service;
    private Function<QueryCall, FlowableDataResponse<FlowableProcessInstance>> queryResponder;

    @BeforeEach
    void setUp() {
        engine = mock(BpmEngine.class);
        when(engine.getBaseUrl()).thenReturn("http://localhost:8080/process-api");
        when(engineService.getSelectedEngine()).thenReturn(engine);
        when(authenticator.createLockAwareAuthInterceptor(engine)).thenReturn(lockAware);
        when(feignClientProvider.createClient(any())).thenAnswer(invocation -> {
            capturedContext.set(invocation.getArgument(0));
            if (capturedContext.get().getClientClass() == FlowableManagementApiClient.class) {
                return managementApi;
            }
            return api;
        });
        stubEmptyDeadletterJobs();
        when(mapper.toRuntimeProcessInstanceData(any())).thenAnswer(invocation -> {
            FlowableProcessInstance source = invocation.getArgument(0);
            if (source == null) {
                return null;
            }
            RuntimeProcessInstanceData target = new RuntimeProcessInstanceData();
            target.setId(source.getId());
            target.setInstanceId(source.getId());
            target.setBusinessKey(source.getBusinessKey());
            target.setProcessDefinitionId(source.getProcessDefinitionId());
            target.setSuspended(Boolean.TRUE.equals(source.getSuspended()));
            target.setHasIncidents(false);
            return target;
        });

        queryCalls.clear();
        queryResponder = call -> page(List.of(), 0);
        when(api.queryProcessInstances(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            QueryCall call = queryCall(invocation);
            queryCalls.add(call);
            return ResponseEntity.ok(queryResponder.apply(call));
        });

        service = new FlowableProcessInstanceServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, mapper);
    }

    @Test
    @DisplayName("Selected engine client uses Flowable decoder and lock-aware authentication")
    void givenSelectedEngine_whenCreateClient_thenFlowableDecoderAndLockAwareAuthUsed() {
        assertThat(service.getRuntimeInstancesCount(null)).isZero();

        assertThat(capturedContext.get().getClientClass()).isEqualTo(FlowableProcessApiClient.class);
        assertThat(capturedContext.get().getUrl()).isEqualTo("http://localhost:8080/process-api");
        assertThat(capturedContext.get().getErrorDecoder()).isInstanceOf(FlowableFeignErrorDecoder.class);
        assertThat(capturedContext.get().getRequestInterceptor()).isSameAs(lockAware);
        assertThat(capturedContext.get().getConnectTimeout()).isNull();
        assertThat(capturedContext.get().getReadTimeout()).isNull();
    }

    @Test
    @DisplayName("Supported runtime filters, tenant, paging and sort are sent in the query request")
    void givenSupportedFilter_whenFindAllRuntimeInstances_thenQueryRequestPopulatedAndPagingSortSent() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setProcessInstanceId("pi-1");
        filter.setProcessInstanceIds(List.of("a", "b", "a", "b"));
        filter.setProcessDefinitionId("invoice:1:abc");
        filter.setProcessDefinitionKey("invoice");
        filter.setBusinessKeyLike("Approval");
        filter.setState(ProcessInstanceState.ACTIVE);
        filter.setActiveActivityIdIn(List.of("task-a", "task-b", "task-a"));
        FlowableProcessInstance row = instance("pi-1");
        queryResponder = call -> page(List.of(row), 1);

        List<RuntimeProcessInstanceData> result = service.findAllRuntimeInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(5)
                .setMaxResults(10)
                .setSort(Sort.by(Sort.Direction.DESC, "startTime")));

        assertThat(result).extracting(RuntimeProcessInstanceData::getId).containsExactly("pi-1");
        assertThat(queryCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isEqualTo(5);
            assertThat(call.size()).isEqualTo(10);
            assertThat(call.sort()).isEqualTo("startTime");
            assertThat(call.order()).isEqualTo("desc");
            FlowableProcessInstanceQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(request.getProcessInstanceIds()).isInstanceOf(LinkedHashSet.class);
            assertThat(request.getProcessInstanceIds()).containsExactly("a", "b");
            assertThat(request.getProcessDefinitionId()).isEqualTo("invoice:1:abc");
            assertThat(request.getProcessDefinitionKey()).isEqualTo("invoice");
            assertThat(request.getProcessBusinessKeyLike()).isEqualTo("%Approval%");
            assertThat(request.getSuspended()).isFalse();
            assertThat(request.getActiveActivityIds()).isInstanceOf(LinkedHashSet.class);
            assertThat(request.getActiveActivityIds()).containsExactly("task-a", "task-b");
            assertThat(request.getTenantId()).isEqualTo("tenant-a");
            assertThat(request.getDeploymentId()).isNull();
        });
    }

    @Test
    @DisplayName("SUSPENDED state sends suspended=true")
    void givenSuspendedStateFilter_whenFindAllRuntimeInstances_thenSuspendedTrueSent() {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setState(ProcessInstanceState.SUSPENDED);
        queryResponder = call -> page(List.of(), 0);

        service.findAllRuntimeInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(queryCalls).singleElement().satisfies(call ->
                assertThat(call.request().getSuspended()).isTrue());
    }

    @Test
    @DisplayName("COMPLETED state is ignored for runtime reads")
    void givenCompletedStateFilter_whenFindAllRuntimeInstances_thenSuspendedOmitted() {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setState(ProcessInstanceState.COMPLETED);
        queryResponder = call -> page(List.of(instance("pi-1")), 1);

        List<RuntimeProcessInstanceData> result = service.findAllRuntimeInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).hasSize(1);
        assertThat(queryCalls).singleElement().satisfies(call ->
                assertThat(call.request().getSuspended()).isNull());
    }

    @Test
    @DisplayName("Blank text and empty collections are omitted without failure")
    void givenBlankTextAndEmptyCollections_whenFindAllRuntimeInstances_thenOptionalFieldsOmitted() {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setProcessInstanceId(" ");
        filter.setProcessInstanceIds(List.of());
        filter.setProcessDefinitionId("");
        filter.setProcessDefinitionKey("  ");
        filter.setBusinessKeyLike("");
        filter.setActiveActivityIdIn(List.of());

        service.findAllRuntimeInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(1));

        assertThat(queryCalls).singleElement().satisfies(call -> {
            FlowableProcessInstanceQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isNull();
            assertThat(request.getProcessInstanceIds()).isNull();
            assertThat(request.getProcessDefinitionId()).isNull();
            assertThat(request.getProcessDefinitionKey()).isNull();
            assertThat(request.getProcessBusinessKeyLike()).isNull();
            assertThat(request.getActiveActivityIds()).isNull();
            assertThat(request.getSuspended()).isNull();
            assertThat(request.getTenantId()).isNull();
        });
    }

    @ParameterizedTest
    @MethodSource("partialPaging")
    @DisplayName("A single null paging value loads all runtime pages with size 500")
    void givenPartialPaging_whenFindAllRuntimeInstances_thenAllPagesLoadedWithSize500(
            ProcessInstanceLoadContext context) {
        queryResponder = call -> {
            if (call.start() == 0) {
                return page(instances(500), 501);
            }
            if (call.start() == 500) {
                return page(List.of(instance("id-500")), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        List<RuntimeProcessInstanceData> result = service.findAllRuntimeInstances(context);

        assertThat(result).hasSize(501);
        assertThat(queryCalls).hasSize(2);
        assertThat(queryCalls).allSatisfy(call -> assertThat(call.size()).isEqualTo(500));
        assertThat(queryCalls.get(1).start()).isEqualTo(500);
    }

    static Stream<Arguments> partialPaging() {
        return Stream.of(
                Arguments.of(new ProcessInstanceLoadContext().setFirstResult(2)),
                Arguments.of(new ProcessInstanceLoadContext().setMaxResults(1)));
    }

    @Test
    @DisplayName("Only the first supported runtime sort property is sent")
    void givenUnsupportedOrMultipleSorts_whenFindAllRuntimeInstances_thenFirstSupportedMappedSortSent() {
        service.findAllRuntimeInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(5)
                .setSort(Sort.by(Sort.Direction.DESC, "unsupported", "businessKey", "startTime")));
        service.findAllRuntimeInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(5)
                .setSort(Sort.by(Sort.Direction.ASC, "unsupported")));

        assertThat(queryCalls).hasSize(2);
        assertThat(queryCalls.get(0).sort()).isEqualTo("businessKey");
        assertThat(queryCalls.get(0).order()).isEqualTo("desc");
        assertThat(queryCalls.get(1).sort()).isNull();
        assertThat(queryCalls.get(1).order()).isNull();
    }

    @Test
    @DisplayName("loadIncidents=true marks instances with deadletter jobs")
    void givenLoadIncidentsTrue_whenFindAllRuntimeInstances_thenHasIncidentsFromDeadletterJobs() {
        queryResponder = call -> page(List.of(instance("pi-1"), instance("pi-2")), 2);
        stubDeadletterJobs(deadletterJob("job-1", "pi-1"));

        List<RuntimeProcessInstanceData> result = service.findAllRuntimeInstances(new ProcessInstanceLoadContext()
                .setLoadIncidents(true)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getHasIncidents()).isTrue();
        assertThat(result.get(1).getHasIncidents()).isFalse();
        assertThat(queryCalls).hasSize(1);
    }

    @Test
    @DisplayName("withIncidents=true returns empty list and zero count when no deadletter jobs exist")
    void givenWithIncidentsFilterAndNoDeadletters_whenFindAllRuntimeInstancesAndCount_thenEmptyZero() {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setWithIncidents(true);
        stubEmptyDeadletterJobs();

        assertThat(service.findAllRuntimeInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10))).isEmpty();
        assertThat(service.getRuntimeInstancesCount(filter)).isZero();
        assertThat(queryCalls).isEmpty();
    }

    @Test
    @DisplayName("withIncidents=true queries runtime instances for deadletter process instance ids")
    void givenWithIncidentsFilter_whenFindAllRuntimeInstances_thenFilteredByDeadletterProcessInstanceIds()
            throws Exception {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setWithIncidents(true);
        stubDeadletterJobs(deadletterJob("job-1", "pi-incident"));
        queryResponder = call -> page(List.of(instance("pi-incident")), 1);

        List<RuntimeProcessInstanceData> result = service.findAllRuntimeInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().getId()).isEqualTo("pi-incident");
        assertThat(queryCalls).hasSize(1);
        assertThat(queryCalls.getFirst().request().getProcessInstanceIds())
                .containsExactlyInAnyOrder("pi-incident");
    }

    @Test
    @DisplayName("unfinished=true is ignored while activeActivityIdIn is sent as activeActivityIds")
    void givenUnfinishedTrueAndActiveActivityIdIn_whenFindAllRuntimeInstances_thenUnfinishedIgnoredAndActiveActivityIdsSent()
            throws Exception {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setUnfinished(true);
        filter.setActiveActivityIdIn(List.of("activity-1"));
        queryResponder = call -> page(List.of(instance("pi-1")), 1);

        List<RuntimeProcessInstanceData> result = service.findAllRuntimeInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getRuntimeInstancesCount(filter);

        assertThat(result).hasSize(1);
        assertThat(count).isEqualTo(1);
        assertThat(queryCalls).hasSize(2);
        assertThat(queryCalls).allSatisfy(call -> {
            FlowableProcessInstanceQueryRequest request = call.request();
            assertThat(request.getActiveActivityIds()).containsExactly("activity-1");
            assertThat(request.getProcessInstanceId()).isNull();
            assertThat(request.getSuspended()).isNull();
            assertThat(request.getProcessDefinitionId()).isNull();
            assertThat(request.getProcessDefinitionKey()).isNull();
            assertThat(request.getProcessInstanceIds()).isNull();
            String json = new JsonMapper().writeValueAsString(request);
            assertThat(json).doesNotContain("unfinished");
            assertThat(json).contains("\"activeActivityIds\":[\"activity-1\"]");
        });
    }

    @Test
    @DisplayName("Runtime count uses a one-row page without sort and returns the response total")
    void givenFilter_whenGetRuntimeInstancesCount_thenOneRowPageNoSortAndTotalReturned() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setProcessInstanceId("pi-1");
        filter.setProcessDefinitionId("invoice:1:abc");
        queryResponder = call -> page(List.of(), 37);

        assertThat(service.getRuntimeInstancesCount(filter)).isEqualTo(37);
        assertThat(queryCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(1);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
            assertThat(call.request().getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(call.request().getProcessDefinitionId()).isEqualTo("invoice:1:abc");
            assertThat(call.request().getTenantId()).isEqualTo("tenant-a");
        });
    }

    @Test
    @DisplayName("Null filter runtime count returns response total")
    void givenNullFilter_whenGetRuntimeInstancesCount_thenTotalReturned() {
        queryResponder = call -> page(List.of(), 3);

        assertThat(service.getRuntimeInstancesCount(null)).isEqualTo(3);
        assertThat(queryCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getProcessInstanceId()).isNull();
            assertThat(call.request().getProcessDefinitionId()).isNull();
            assertThat(call.request().getProcessDefinitionKey()).isNull();
            assertThat(call.request().getDeploymentId()).isNull();
            assertThat(call.request().getTenantId()).isNull();
        });
    }

    @Test
    @DisplayName("Connection error on runtime list returns an empty list")
    void givenConnectionError_whenFindAllRuntimeInstances_thenEmptyListReturned() {
        RuntimeException connectionFailure = new RuntimeException(new ConnectException("Connection refused"));
        queryResponder = call -> {
            throw connectionFailure;
        };

        assertThat(service.findAllRuntimeInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(10))).isEmpty();
    }

    @Test
    @DisplayName("Connection error on runtime count throws EngineConnectionFailedException with -1 status")
    void givenConnectionError_whenGetRuntimeInstancesCount_thenEngineConnectionFailedExceptionThrown() {
        RuntimeException connectionFailure = new RuntimeException(new ConnectException("Connection refused"));
        queryResponder = call -> {
            throw connectionFailure;
        };

        assertThatThrownBy(() -> service.getRuntimeInstancesCount(null))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    @Test
    @DisplayName("No selected engine returns empty, zero and -1 according to the method policy")
    void givenNoSelectedEngine_whenReads_thenEmptyZeroAndCountsMinusOne() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThat(service.findAllRuntimeInstances(new ProcessInstanceLoadContext())).isEmpty();
        assertThat(service.getRuntimeInstancesCount(null)).isZero();
        assertThat(service.getCountByProcessDefinitionId("invoice:1:abc")).isEqualTo(-1);
        assertThat(service.getCountByDeploymentId("deployment-1")).isEqualTo(-1);
        assertThat(service.getCountByProcessDefinitionKey("invoice")).isEqualTo(-1);
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Count by process definition id sends only that id and tenant on a one-row page")
    void givenFilter_whenGetCountByProcessDefinitionId_thenRuntimeQueryWithDefinitionIdTenantAndTotal() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        queryResponder = call -> page(List.of(), 2);

        assertThat(service.getCountByProcessDefinitionId("invoice:1:abc")).isEqualTo(2);
        assertThat(queryCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(1);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
            FlowableProcessInstanceQueryRequest request = call.request();
            assertThat(request.getProcessDefinitionId()).isEqualTo("invoice:1:abc");
            assertThat(request.getTenantId()).isEqualTo("tenant-a");
            assertThat(request.getDeploymentId()).isNull();
            assertThat(request.getProcessDefinitionKey()).isNull();
            assertThat(request.getProcessInstanceId()).isNull();
            assertThat(request.getProcessInstanceIds()).isNull();
        });
    }

    @Test
    @DisplayName("Count by deployment id sends only that id and tenant on a one-row page")
    void givenFilter_whenGetCountByDeploymentId_thenRuntimeQueryWithDeploymentIdTenantAndTotal() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        queryResponder = call -> page(List.of(), 4);

        assertThat(service.getCountByDeploymentId("deployment-1")).isEqualTo(4);
        assertThat(queryCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(1);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
            FlowableProcessInstanceQueryRequest request = call.request();
            assertThat(request.getDeploymentId()).isEqualTo("deployment-1");
            assertThat(request.getTenantId()).isEqualTo("tenant-a");
            assertThat(request.getProcessDefinitionId()).isNull();
            assertThat(request.getProcessDefinitionKey()).isNull();
            assertThat(request.getProcessInstanceId()).isNull();
            assertThat(request.getProcessInstanceIds()).isNull();
        });
    }

    @Test
    @DisplayName("Count by process definition key sends only that key and tenant on a one-row page")
    void givenFilter_whenGetCountByProcessDefinitionKey_thenRuntimeQueryWithKeyTenantAndTotal() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        queryResponder = call -> page(List.of(), 5);

        assertThat(service.getCountByProcessDefinitionKey("invoice")).isEqualTo(5);
        assertThat(queryCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(1);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
            FlowableProcessInstanceQueryRequest request = call.request();
            assertThat(request.getProcessDefinitionKey()).isEqualTo("invoice");
            assertThat(request.getTenantId()).isEqualTo("tenant-a");
            assertThat(request.getProcessDefinitionId()).isNull();
            assertThat(request.getDeploymentId()).isNull();
            assertThat(request.getProcessInstanceId()).isNull();
            assertThat(request.getProcessInstanceIds()).isNull();
        });
    }

    @Test
    @DisplayName("Connection error, null body, non-success and no engine return -1 for countBy methods")
    void givenConnectionOrNullBodyOrEngineNotSelected_whenGetCountBy_thenMinusOneReturned() {
        RuntimeException connectionFailure = new RuntimeException(new ConnectException("Connection refused"));
        queryResponder = call -> {
            throw connectionFailure;
        };
        assertThat(service.getCountByProcessDefinitionId("def")).isEqualTo(-1);
        assertThat(service.getCountByDeploymentId("dep")).isEqualTo(-1);
        assertThat(service.getCountByProcessDefinitionKey("key")).isEqualTo(-1);

        queryResponder = call -> null;
        assertThat(service.getCountByProcessDefinitionId("def")).isEqualTo(-1);
        assertThat(service.getCountByDeploymentId("dep")).isEqualTo(-1);
        assertThat(service.getCountByProcessDefinitionKey("key")).isEqualTo(-1);

        when(api.queryProcessInstances(any(), any(), any(), any(), any()))
                .thenReturn(ResponseEntity.status(500).build());
        assertThat(service.getCountByProcessDefinitionId("def")).isEqualTo(-1);

        when(engineService.getSelectedEngine()).thenReturn(null);
        assertThat(service.getCountByProcessDefinitionId("def")).isEqualTo(-1);
        assertThat(service.getCountByDeploymentId("dep")).isEqualTo(-1);
        assertThat(service.getCountByProcessDefinitionKey("key")).isEqualTo(-1);
    }

    @Test
    @DisplayName("Non-not-found remote errors propagate unchanged from countBy methods")
    void givenRemoteBadRequest_whenGetCountBy_thenExceptionPropagated() {
        RemoteProcessEngineException failure = new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad request")
                .withResponseMessage("Invalid query");
        queryResponder = call -> {
            throw failure;
        };

        assertThatThrownBy(() -> service.getCountByProcessDefinitionId("def")).isSameAs(failure);
        assertThatThrownBy(() -> service.getCountByDeploymentId("dep")).isSameAs(failure);
        assertThatThrownBy(() -> service.getCountByProcessDefinitionKey("key")).isSameAs(failure);
    }

    @Test
    @DisplayName("Null response, body and page data are handled safely for runtime reads")
    void givenNullBodyAndNullData_whenRuntimeReads_thenSafeResults() {
        when(api.queryProcessInstances(any(), any(), any(), any(), any())).thenReturn(null);
        assertThat(service.findAllRuntimeInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(1))).isEmpty();
        assertThat(service.getRuntimeInstancesCount(null)).isZero();
        assertThat(service.getCountByProcessDefinitionId("def")).isEqualTo(-1);

        when(api.queryProcessInstances(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                ResponseEntity.ok(queryResponder.apply(queryCall(invocation))));
        queryResponder = call -> null;
        assertThat(service.findAllRuntimeInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(1))).isEmpty();
        assertThat(service.getRuntimeInstancesCount(null)).isZero();

        queryResponder = call -> {
            FlowableDataResponse<FlowableProcessInstance> response = page(List.of(), 0);
            response.setData(null);
            return response;
        };
        assertThat(service.findAllRuntimeInstances(new ProcessInstanceLoadContext())).isEmpty();
    }

    private static FlowableDataResponse<FlowableProcessInstance> page(List<FlowableProcessInstance> instances,
                                                                       long total) {
        FlowableDataResponse<FlowableProcessInstance> response = new FlowableDataResponse<>();
        response.setData(instances);
        response.setTotal(total);
        response.setSize(instances.size());
        return response;
    }

    private static List<FlowableProcessInstance> instances(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> instance("id-" + index))
                .toList();
    }

    private static FlowableProcessInstance instance(String id) {
        FlowableProcessInstance instance = new FlowableProcessInstance();
        instance.setId(id);
        instance.setSuspended(false);
        return instance;
    }

    private static QueryCall queryCall(InvocationOnMock invocation) {
        return new QueryCall(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2),
                invocation.getArgument(3), invocation.getArgument(4));
    }

    private record QueryCall(FlowableProcessInstanceQueryRequest request, Integer start, Integer size,
                             String sort, String order) {
    }

    private void stubEmptyDeadletterJobs() {
        when(managementApi.listDeadletterJobs(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any()))
                .thenReturn(ResponseEntity.ok(deadletterPage(List.of())));
    }

    private void stubDeadletterJobs(FlowableJobResponse... jobs) {
        when(managementApi.listDeadletterJobs(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any()))
                .thenReturn(ResponseEntity.ok(deadletterPage(List.of(jobs))));
    }

    private static FlowableJobResponse deadletterJob(String id, String processInstanceId) {
        FlowableJobResponse job = new FlowableJobResponse();
        job.setId(id);
        job.setProcessInstanceId(processInstanceId);
        return job;
    }

    private static FlowableDataResponse<FlowableJobResponse> deadletterPage(List<FlowableJobResponse> jobs) {
        FlowableDataResponse<FlowableJobResponse> response = new FlowableDataResponse<>();
        response.setData(jobs);
        response.setTotal(jobs.size());
        return response;
    }
}
