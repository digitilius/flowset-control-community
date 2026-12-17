/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.processinstance.impl;

import com.vaadin.flow.router.QueryParameters;
import feign.FeignException;
import feign.RequestInterceptor;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.ProcessInstanceFilter;
import io.flowset.control.entity.processinstance.ProcessInstanceData;
import io.flowset.control.entity.processinstance.ProcessInstanceState;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableProcessInstanceMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableHistoricProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricProcessInstanceQueryRequest;
import io.flowset.control.restsupport.flowable.FlowableJobResponse;
import io.flowset.control.restsupport.flowable.FlowableManagementApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessDefinition;
import io.flowset.control.restsupport.flowable.FlowableProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableProcessInstanceQueryRequest;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.processinstance.ProcessInstanceLoadContext;
import io.flowset.control.view.processinstance.ProcessInstanceViewMode;
import io.jmix.core.Sort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.http.ResponseEntity;

import java.net.ConnectException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static io.flowset.control.facet.urlqueryparameters.ProcessInstanceListQueryParamBinder.BUSINESS_KEY_FILTER_PARAM;
import static io.flowset.control.facet.urlqueryparameters.ProcessInstanceListQueryParamBinder.END_AFTER_FILTER_PARAM;
import static io.flowset.control.facet.urlqueryparameters.ProcessInstanceListQueryParamBinder.END_BEFORE_FILTER_PARAM;
import static io.flowset.control.facet.urlqueryparameters.ProcessInstanceListQueryParamBinder.HAS_INCIDENTS_FILTER_PARAM;
import static io.flowset.control.facet.urlqueryparameters.ProcessInstanceListQueryParamBinder.INSTANCE_ID_FILTER_PARAM;
import static io.flowset.control.facet.urlqueryparameters.ProcessInstanceListQueryParamBinder.STARTED_AFTER_FILTER_PARAM;
import static io.flowset.control.facet.urlqueryparameters.ProcessInstanceListQueryParamBinder.STARTED_BEFORE_FILTER_PARAM;
import static io.flowset.control.facet.urlqueryparameters.ProcessInstanceListQueryParamBinder.STATE_FILTER_PARAM;
import static io.flowset.control.view.util.FilterQueryParamUtils.getBooleanParam;
import static io.flowset.control.view.util.FilterQueryParamUtils.getLocalDateTimeParam;
import static io.flowset.control.view.util.FilterQueryParamUtils.getSingleParam;
import static io.flowset.control.view.util.FilterQueryParamUtils.getStringParam;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FlowableHistoricProcessInstanceServiceImplTest {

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
    private final List<HistoricCall> historicCalls = new ArrayList<>();
    private final List<RuntimeCall> runtimeCalls = new ArrayList<>();
    private final List<String> detailCalls = new ArrayList<>();
    private final List<String> definitionCalls = new ArrayList<>();

    private FlowableProcessInstanceServiceImpl service;
    private Function<HistoricCall, FlowableDataResponse<FlowableHistoricProcessInstance>> historicResponder;
    private Function<RuntimeCall, FlowableDataResponse<FlowableProcessInstance>> runtimeResponder;
    private Function<String, ResponseEntity<FlowableHistoricProcessInstance>> detailResponder;
    private Function<String, ResponseEntity<FlowableProcessDefinition>> definitionResponder;

    @BeforeEach
    void setUp() {
        BpmEngine engine = mock(BpmEngine.class);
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
        when(mapper.toProcessInstanceData(any(), anyBoolean())).thenAnswer(invocation -> {
            FlowableHistoricProcessInstance source = invocation.getArgument(0);
            if (source == null) {
                return null;
            }
            boolean suspended = invocation.getArgument(1);
            return mapForTest(source, suspended);
        });

        historicCalls.clear();
        runtimeCalls.clear();
        detailCalls.clear();
        definitionCalls.clear();
        historicResponder = call -> historicPage(List.of(), 0);
        runtimeResponder = call -> runtimePage(List.of(), 0);
        detailResponder = id -> null;
        definitionResponder = id -> null;

        when(api.queryHistoricProcessInstances(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            HistoricCall call = historicCall(invocation);
            historicCalls.add(call);
            return ResponseEntity.ok(historicResponder.apply(call));
        });
        when(api.queryProcessInstances(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            RuntimeCall call = runtimeCall(invocation);
            runtimeCalls.add(call);
            return ResponseEntity.ok(runtimeResponder.apply(call));
        });
        when(api.getHistoricProcessInstance(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            detailCalls.add(id);
            return detailResponder.apply(id);
        });
        when(api.getProcessDefinition(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            definitionCalls.add(id);
            return definitionResponder.apply(id);
        });

        service = new FlowableProcessInstanceServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, mapper);
    }

    @Test
    @DisplayName("Historic read uses Flowable decoder and lock-aware authentication")
    void givenSelectedEngine_whenCreateClient_thenFlowableDecoderAndLockAwareAuthUsed() {
        assertThat(service.findAllHistoricInstances(new ProcessInstanceLoadContext())).isEmpty();

        assertThat(capturedContext.get().getClientClass()).isEqualTo(FlowableProcessApiClient.class);
        assertThat(capturedContext.get().getUrl()).isEqualTo("http://localhost:8080/process-api");
        assertThat(capturedContext.get().getErrorDecoder()).isInstanceOf(FlowableFeignErrorDecoder.class);
        assertThat(capturedContext.get().getRequestInterceptor()).isSameAs(lockAware);
    }

    @Test
    @DisplayName("Supported historic filters, tenant, ISO dates, paging and sort are sent in the query request")
    void givenSupportedHistoryFilters_whenFindAllHistoricInstances_thenPostedBodySortPagingAndDatesSent() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setProcessInstanceId("pi-1");
        filter.setProcessInstanceIds(List.of("a", "b", "a"));
        filter.setProcessDefinitionId("invoice:1:abc");
        filter.setProcessDefinitionKey("invoice");
        filter.setBusinessKeyLike("Approval");
        filter.setActiveActivityIdIn(List.of("task-a", "task-a"));
        filter.setState(ProcessInstanceState.COMPLETED);
        filter.setStartTimeAfter(OffsetDateTime.parse("2024-01-01T10:00:00+02:00"));
        filter.setStartTimeBefore(OffsetDateTime.parse("2024-01-02T00:00:00Z"));
        filter.setEndTimeAfter(OffsetDateTime.parse("2024-01-03T00:00:00Z"));
        filter.setEndTimeBefore(OffsetDateTime.parse("2024-01-04T00:00:00Z"));
        FlowableHistoricProcessInstance row = historic("pi-1", "completed", "invoice:1:abc");
        historicResponder = call -> historicPage(List.of(row), 1);

        List<ProcessInstanceData> result = service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(2)
                .setMaxResults(20)
                .setSort(Sort.by(Sort.Direction.DESC, "startTime")));

        assertThat(result).extracting(ProcessInstanceData::getId).containsExactly("pi-1");
        assertThat(historicCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isEqualTo(2);
            assertThat(call.size()).isEqualTo(20);
            assertThat(call.sort()).isEqualTo("startTime");
            assertThat(call.order()).isEqualTo("desc");
            FlowableHistoricProcessInstanceQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(request.getProcessInstanceIds()).containsExactly("a", "b");
            assertThat(request.getProcessDefinitionId()).isEqualTo("invoice:1:abc");
            assertThat(request.getProcessDefinitionKey()).isEqualTo("invoice");
            assertThat(request.getProcessBusinessKeyLike()).isEqualTo("%Approval%");
            assertThat(request.getFinished()).isTrue();
            assertThat(request.getActiveActivityIds()).containsExactly("task-a");
            assertThat(request.getStartedAfter()).isEqualTo("2024-01-01T08:00:00Z");
            assertThat(request.getStartedBefore()).isEqualTo("2024-01-02T00:00:00Z");
            assertThat(request.getFinishedAfter()).isEqualTo("2024-01-03T00:00:00Z");
            assertThat(request.getFinishedBefore()).isEqualTo("2024-01-04T00:00:00Z");
            assertThat(request.getTenantId()).isEqualTo("tenant-a");
        });
        assertThat(runtimeCalls).isEmpty();
    }

    @Test
    @DisplayName("COMPLETED state sends finished=true without emulation")
    void givenStateCompletedFilter_whenFindAllHistoricInstances_thenFinishedTrueSent() {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setState(ProcessInstanceState.COMPLETED);
        historicResponder = call -> historicPage(List.of(historic("pi-1", "completed", "invoice:1:abc")), 1);

        List<ProcessInstanceData> result = service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).hasSize(1);
        assertThat(historicCalls).singleElement().satisfies(call ->
                assertThat(call.request().getFinished()).isTrue());
        assertThat(runtimeCalls).isEmpty();
    }

    @Test
    @DisplayName("unfinished=true sends finished=false")
    void givenUnfinishedFilter_whenFindAllHistoricInstances_thenFinishedFalseSent() {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setUnfinished(true);
        historicResponder = call -> historicPage(List.of(historic("pi-1", "completed", "invoice:1:abc")), 1);

        service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(historicCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getFinished()).isFalse();
            assertThat(call.size()).isEqualTo(10);
        });
    }

    @Test
    @DisplayName("ACTIVE state loads all unfinished history and filters by runtime suspended lookup")
    void givenActiveStateFilter_whenFindAllHistoricInstances_thenUnfinishedHistoryFilteredByRuntimeSuspendedLookup() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setState(ProcessInstanceState.ACTIVE);
        FlowableHistoricProcessInstance active = historic("pi-active", "running", "invoice:1:abc");
        FlowableHistoricProcessInstance suspended = historic("pi-suspended", "running", "invoice:1:abc");
        historicResponder = call -> historicPage(List.of(active, suspended), 2);
        runtimeResponder = call -> runtimePage(List.of(runtimeInstance("pi-suspended")), 1);

        List<ProcessInstanceData> result = service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).extracting(ProcessInstanceData::getId).containsExactly("pi-active");
        assertThat(result.getFirst().getSuspended()).isFalse();
        assertThat(result.getFirst().getState()).isEqualTo(ProcessInstanceState.ACTIVE);
        assertThat(historicCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getFinished()).isFalse();
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
        });
        assertThat(runtimeCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getSuspended()).isTrue();
            assertThat(call.request().getProcessInstanceIds())
                    .containsExactlyInAnyOrder("pi-active", "pi-suspended");
            assertThat(call.request().getTenantId()).isEqualTo("tenant-a");
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(2);
            assertThat(call.sort()).isNull();
        });
    }

    @Test
    @DisplayName("SUSPENDED state keeps only rows returned by the runtime suspended lookup")
    void givenSuspendedStateFilter_whenFindAllHistoricInstances_thenOnlySuspendedRowsReturnedWithSuspendedTrue() {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setState(ProcessInstanceState.SUSPENDED);
        FlowableHistoricProcessInstance active = historic("pi-active", "running", "invoice:1:abc");
        FlowableHistoricProcessInstance suspended = historic("pi-suspended", "running", "invoice:1:abc");
        historicResponder = call -> historicPage(List.of(active, suspended), 2);
        runtimeResponder = call -> runtimePage(List.of(runtimeInstance("pi-suspended")), 1);

        List<ProcessInstanceData> result = service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).extracting(ProcessInstanceData::getId).containsExactly("pi-suspended");
        assertThat(result.getFirst().getSuspended()).isTrue();
        assertThat(result.getFirst().getState()).isEqualTo(ProcessInstanceState.SUSPENDED);
    }

    @Test
    @DisplayName("ACTIVE state count returns emulated filtered size without a size-one count query")
    void givenActiveStateFilter_whenGetHistoricInstancesCount_thenEmulatedFilteredSizeReturned() {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setState(ProcessInstanceState.ACTIVE);
        historicResponder = call -> historicPage(List.of(
                historic("pi-active", "running", "invoice:1:abc"),
                historic("pi-suspended", "running", "invoice:1:abc")), 2);
        runtimeResponder = call -> runtimePage(List.of(runtimeInstance("pi-suspended")), 1);

        assertThat(service.getHistoricInstancesCount(filter)).isEqualTo(1);
        assertThat(historicCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.request().getFinished()).isFalse();
        });
        assertThat(runtimeCalls).hasSize(1);
    }

    @Test
    @DisplayName("ACTIVE state sorting and paging happen client-side over filtered rows")
    void givenActiveStateFilterWithSortAndPaging_whenFindAllHistoricInstances_thenFilteredRowsSortedAndPagedClientSide() {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setState(ProcessInstanceState.ACTIVE);
        FlowableHistoricProcessInstance r1 = historic("r1", "running", "invoice:1:abc");
        r1.setStartTime("2024-01-01T10:00:00Z");
        FlowableHistoricProcessInstance r2 = historic("r2", "running", "invoice:1:abc");
        r2.setStartTime("2024-01-03T10:00:00Z");
        FlowableHistoricProcessInstance r3 = historic("r3", "running", "invoice:1:abc");
        r3.setStartTime("2024-01-02T10:00:00Z");
        FlowableHistoricProcessInstance r4 = historic("r4", "running", "invoice:1:abc");
        r4.setStartTime("2024-01-04T10:00:00Z");
        historicResponder = call -> historicPage(List.of(r1, r2, r3, r4), 4);
        runtimeResponder = call -> runtimePage(List.of(runtimeInstance("r4")), 1);

        List<ProcessInstanceData> result = service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(1)
                .setMaxResults(1)
                .setSort(Sort.by(Sort.Direction.DESC, "startTime")));

        assertThat(result).extracting(ProcessInstanceData::getId).containsExactly("r3");
        assertThat(historicCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isNull();
        });
        assertThat(runtimeCalls).hasSize(1);
    }

    @Test
    @DisplayName("Unpaged ACTIVE state returns all filtered rows instead of one page")
    void givenActiveStateFilterWithoutFullPaging_whenFindAllHistoricInstances_thenAllFilteredRowsReturned() {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setState(ProcessInstanceState.ACTIVE);
        historicResponder = call -> historicPage(List.of(
                historic("r1", "running", "invoice:1:abc"),
                historic("r2", "running", "invoice:1:abc"),
                historic("r3", "running", "invoice:1:abc")), 3);
        runtimeResponder = call -> runtimePage(List.of(runtimeInstance("r2")), 1);

        List<ProcessInstanceData> result = service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(1));

        assertThat(result).extracting(ProcessInstanceData::getId).containsExactlyInAnyOrder("r1", "r3");
    }

    @Test
    @DisplayName("processDefinitionKey sort loads all rows, sorts client-side by key desc with id tie-breaker and pages")
    void givenProcessDefinitionKeySortWithPaging_whenFindAllHistoricInstances_thenLoadedSortedClientSideAndPaged() {
        historicResponder = call -> historicPage(List.of(
                historic("a", "completed", "zeta:1:x"),
                historic("c", "completed", "alpha:1:y"),
                historic("b", "completed", "alpha:1:z"),
                historic("d", "completed", null),
                historic("e", "completed", "alpha:2:w")), 5);

        List<ProcessInstanceData> result = service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(2)
                .setSort(Sort.by(Sort.Direction.DESC, "processDefinitionKey")));

        assertThat(result).extracting(ProcessInstanceData::getId).containsExactly("a", "b");
        assertThat(historicCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
        });
        assertThat(runtimeCalls).isEmpty();
    }

    @Test
    @DisplayName("Unpaged processDefinitionKey sort puts null keys last and orders equal keys by id ascending")
    void givenProcessDefinitionKeySortUnpaged_whenFindAllHistoricInstances_thenClientSortedAllRows() {
        historicResponder = call -> historicPage(List.of(
                historic("a", "completed", "zeta:1:x"),
                historic("c", "completed", "alpha:1:y"),
                historic("b", "completed", "alpha:1:z"),
                historic("d", "completed", null)), 4);

        List<ProcessInstanceData> result = service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setSort(Sort.by(Sort.Direction.ASC, "processDefinitionKey")));

        assertThat(result).extracting(ProcessInstanceData::getId).containsExactly("b", "c", "a", "d");
    }

    @Test
    @DisplayName("Emulated state supports client-side processDefinitionKey sorting")
    void givenEmulatedStateAndProcessDefinitionKeySort_whenFindAllHistoricInstances_thenSortedClientSide() {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setState(ProcessInstanceState.ACTIVE);
        historicResponder = call -> historicPage(List.of(
                historic("a", "running", "alpha:1:x"),
                historic("b", "running", "zeta:1:y"),
                historic("c", "running", null)), 3);

        List<ProcessInstanceData> result = service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setSort(Sort.by(Sort.Direction.DESC, "processDefinitionKey")));

        assertThat(result).extracting(ProcessInstanceData::getId).containsExactly("b", "a", "c");
    }

    @Test
    @DisplayName("Normal history page resolves suspended flags for running rows in one batch")
    void givenNormalHistoryPageWithRunningRows_whenFindAllHistoricInstances_thenRunningSuspendedFlagsResolvedInBatch() {
        FlowableHistoricProcessInstance suspended = historic("pi-suspended", "running", "invoice:1:abc");
        FlowableHistoricProcessInstance active = historic("pi-active", "running", "invoice:1:abc");
        FlowableHistoricProcessInstance completed = historic("pi-completed", "completed", "invoice:1:abc");
        completed.setEndTime("2024-01-01T12:00:00Z");
        historicResponder = call -> historicPage(List.of(suspended, active, completed), 3);
        runtimeResponder = call -> runtimePage(List.of(runtimeInstance("pi-suspended")), 1);

        List<ProcessInstanceData> result = service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).hasSize(3);
        assertThat(result.get(0).getSuspended()).isTrue();
        assertThat(result.get(0).getState()).isEqualTo(ProcessInstanceState.SUSPENDED);
        assertThat(result.get(1).getSuspended()).isFalse();
        assertThat(result.get(1).getState()).isEqualTo(ProcessInstanceState.ACTIVE);
        assertThat(result.get(2).getSuspended()).isFalse();
        assertThat(result.get(2).getComplete()).isTrue();
        assertThat(result.get(2).getState()).isEqualTo(ProcessInstanceState.COMPLETED);
        assertThat(runtimeCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getProcessInstanceIds())
                    .containsExactly("pi-suspended", "pi-active");
            assertThat(call.request().getSuspended()).isTrue();
        });
    }

    @ParameterizedTest
    @MethodSource("partialPaging")
    @DisplayName("A single null paging value loads all historic pages with size 500")
    void givenPartialPaging_whenFindAllHistoricInstances_thenAllPagesLoadedWithSize500(
            ProcessInstanceLoadContext context) {
        historicResponder = call -> {
            if (call.start() == 0) {
                return historicPage(historicCompletedRows(500), 501);
            }
            if (call.start() == 500) {
                return historicPage(List.of(historic("id-500", "completed", "invoice:1:abc")), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        List<ProcessInstanceData> result = service.findAllHistoricInstances(context);

        assertThat(result).hasSize(501);
        assertThat(historicCalls).hasSize(2);
        assertThat(historicCalls).allSatisfy(call -> assertThat(call.size()).isEqualTo(500));
        assertThat(historicCalls.get(1).start()).isEqualTo(500);
    }

    static Stream<Arguments> partialPaging() {
        return Stream.of(
                Arguments.of(new ProcessInstanceLoadContext().setFirstResult(2)),
                Arguments.of(new ProcessInstanceLoadContext().setMaxResults(1)));
    }

    @Test
    @DisplayName("Only the first supported historic sort property is sent; processDefinitionKey-only stays server-default")
    void givenUnsupportedOrMultipleSorts_whenFindAllHistoricInstances_thenFirstSupportedMappedSortSent() {
        service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(5)
                .setSort(Sort.by(Sort.Direction.DESC, "unsupported", "instanceId", "startTime")));
        service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(5)
                .setSort(Sort.by(Sort.Direction.ASC, "unsupported", "processDefinitionKey")));
        service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(5)
                .setSort(Sort.by(Sort.Direction.ASC, "unsupported")));

        assertThat(historicCalls).hasSize(3);
        assertThat(historicCalls.get(0).sort()).isEqualTo("processInstanceId");
        assertThat(historicCalls.get(0).order()).isEqualTo("desc");
        assertThat(historicCalls.get(1).sort()).isNull();
        assertThat(historicCalls.get(1).order()).isNull();
        assertThat(historicCalls.get(2).sort()).isNull();
        assertThat(historicCalls.get(2).order()).isNull();
    }

    @Test
    @DisplayName("Historic count uses a one-row unsorted page and returns response total")
    void givenFilter_whenGetHistoricInstancesCount_thenOneRowPageNoSortAndTotalReturned() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setProcessInstanceId("pi-1");
        filter.setProcessDefinitionId("invoice:1:abc");
        historicResponder = call -> historicPage(List.of(), 37);

        assertThat(service.getHistoricInstancesCount(filter)).isEqualTo(37);
        assertThat(historicCalls).singleElement().satisfies(call -> {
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
    @DisplayName("Null filter historic count returns response total")
    void givenNullFilter_whenGetHistoricInstancesCount_thenTotalReturned() {
        historicResponder = call -> historicPage(List.of(), 3);

        assertThat(service.getHistoricInstancesCount(null)).isEqualTo(3);
        assertThat(historicCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getProcessInstanceId()).isNull();
            assertThat(call.request().getProcessDefinitionId()).isNull();
            assertThat(call.request().getProcessDefinitionKey()).isNull();
            assertThat(call.request().getTenantId()).isNull();
        });
    }

    @Test
    @DisplayName("withIncidents=true returns empty list and zero count when no deadletter jobs exist")
    void givenWithIncidentsFilter_whenFindAllHistoricInstancesAndCount_thenEmptyZero() {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setWithIncidents(true);
        stubEmptyDeadletterJobs();

        assertThat(service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10))).isEmpty();
        assertThat(service.getHistoricInstancesCount(filter)).isZero();
        assertThat(historicCalls).isEmpty();
    }

    @Test
    @DisplayName("loadIncidents=true marks historic instances using deadletter jobs")
    void givenLoadIncidentsTrue_whenFindAllHistoricInstances_thenHasIncidentsFromDeadletterJobs() {
        historicResponder = call -> historicPage(List.of(
                historic("pi-1", "completed", "invoice:1:abc"),
                historic("pi-2", "running", "invoice:1:abc")), 2);
        stubDeadletterJobs(deadletterJob("job-1", "pi-2"));

        List<ProcessInstanceData> result = service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setLoadIncidents(true)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getHasIncidents()).isFalse();
        assertThat(result.get(1).getHasIncidents()).isTrue();
        assertThat(historicCalls).hasSize(1);
    }

    @Test
    @DisplayName("Detail loads historic instance, verifies tenant and maps finished row without runtime lookup")
    void givenProcessInstanceId_whenGetProcessInstanceById_thenHistoricGetTenantMatchAndMappingUsed() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableHistoricProcessInstance row = historic("pi-1", "completed", "invoice:3:abc");
        row.setTenantId("tenant-a");
        detailResponder = id -> ResponseEntity.ok(row);

        ProcessInstanceData result = service.getProcessInstanceById("pi-1");

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("pi-1");
        assertThat(result.getProcessDefinitionKey()).isEqualTo("invoice");
        assertThat(result.getProcessDefinitionVersion()).isEqualTo(3);
        assertThat(result.getSuspended()).isFalse();
        assertThat(result.getState()).isEqualTo(ProcessInstanceState.COMPLETED);
        assertThat(detailCalls).containsExactly("pi-1");
        assertThat(runtimeCalls).isEmpty();
        assertThat(definitionCalls).isEmpty();
    }

    @Test
    @DisplayName("Running detail row resolves suspended flag from runtime query")
    void givenRunningProcessInstance_whenGetProcessInstanceById_thenRuntimeSuspendedFlagApplied() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableHistoricProcessInstance row = historic("pi-1", "running", "invoice:1:abc");
        row.setTenantId("tenant-a");
        detailResponder = id -> ResponseEntity.ok(row);
        runtimeResponder = call -> runtimePage(List.of(runtimeInstance("pi-1")), 1);

        ProcessInstanceData result = service.getProcessInstanceById("pi-1");

        assertThat(result).isNotNull();
        assertThat(result.getSuspended()).isTrue();
        assertThat(result.getState()).isEqualTo(ProcessInstanceState.SUSPENDED);
        assertThat(runtimeCalls).singleElement().satisfies(call -> {
            assertThat(call.request().getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(call.request().getSuspended()).isTrue();
            assertThat(call.request().getTenantId()).isEqualTo("tenant-a");
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(1);
        });
    }

    @Test
    @DisplayName("Running detail with empty runtime lookup data maps suspended false")
    void givenRunningProcessInstanceWithoutSuspendedRuntimeRow_whenGetProcessInstanceById_thenSuspendedFalse() {
        FlowableHistoricProcessInstance row = historic("pi-1", "running", "invoice:1:abc");
        detailResponder = id -> ResponseEntity.ok(row);

        ProcessInstanceData result = service.getProcessInstanceById("pi-1");

        assertThat(result).isNotNull();
        assertThat(result.getSuspended()).isFalse();
        assertThat(result.getState()).isEqualTo(ProcessInstanceState.ACTIVE);
        assertThat(runtimeCalls).hasSize(1);
    }

    @Test
    @DisplayName("Finished detail rows do not call the runtime suspended lookup")
    void givenFinishedProcessInstance_whenGetProcessInstanceById_thenNoRuntimeSuspendedLookup() {
        for (String state : List.of("completed", "cancelled")) {
            FlowableHistoricProcessInstance row = historic("pi-" + state, state, "invoice:1:abc");
            row.setEndTime("2024-01-01T12:00:00Z");
            detailResponder = id -> ResponseEntity.ok(row);

            ProcessInstanceData result = service.getProcessInstanceById("pi-" + state);

            assertThat(result).isNotNull();
            assertThat(result.getSuspended()).isFalse();
            assertThat(result.getComplete()).isTrue();
        }
        assertThat(runtimeCalls).isEmpty();
    }

    @Test
    @DisplayName("Cross-tenant detail returns null without runtime lookup")
    void givenCrossTenantInstance_whenGetProcessInstanceById_thenNullWithoutRuntimeLookup() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        FlowableHistoricProcessInstance row = historic("pi-1", "running", "invoice:1:abc");
        row.setTenantId("tenant-b");
        detailResponder = id -> ResponseEntity.ok(row);

        assertThat(service.getProcessInstanceById("pi-1")).isNull();
        assertThat(runtimeCalls).isEmpty();
    }

    @Test
    @DisplayName("Null current tenant does not send tenantId and does not reject detail")
    void givenNullCurrentTenant_whenGetProcessInstanceById_thenNoTenantSentAndInstanceReturned() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn(null);
        FlowableHistoricProcessInstance row = historic("pi-1", "running", "invoice:1:abc");
        row.setTenantId("tenant-a");
        detailResponder = id -> ResponseEntity.ok(row);

        ProcessInstanceData result = service.getProcessInstanceById("pi-1");

        assertThat(result).isNotNull();
        assertThat(runtimeCalls).singleElement().satisfies(call ->
                assertThat(call.request().getTenantId()).isNull());
    }

    @Test
    @DisplayName("Empty string and null tenants are treated as equal in detail check")
    void givenEmptyStringCurrentTenantAndNullResponseTenant_whenGetProcessInstanceById_thenInstanceReturned() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("");
        FlowableHistoricProcessInstance row = historic("pi-1", "completed", "invoice:1:abc");
        row.setTenantId(null);
        detailResponder = id -> ResponseEntity.ok(row);

        assertThat(service.getProcessInstanceById("pi-1")).isNotNull();
    }

    @Test
    @DisplayName("Not-found errors return null for detail")
    void givenNotFoundErrors_whenGetProcessInstanceById_thenNullReturned() {
        RemoteProcessEngineException notFoundType = new RemoteProcessEngineException("missing")
                .withEngineExceptionType("Not found")
                .withResponseMessage("No such process instance");
        RemoteProcessEngineException notFoundMessage = new RemoteProcessEngineException("missing")
                .withEngineExceptionType("SomeType")
                .withResponseMessage("Could not find a process instance with id 'missing'.");
        FeignException feignNotFound = mock(FeignException.class);
        when(feignNotFound.status()).thenReturn(404);

        for (RuntimeException failure : List.of(notFoundType, notFoundMessage, feignNotFound)) {
            detailResponder = id -> {
                throw failure;
            };
            assertThat(service.getProcessInstanceById("missing")).isNull();
        }
    }

    @Test
    @DisplayName("Connection errors throw EngineConnectionFailedException with -1 status for historic reads")
    void givenConnectionError_whenHistoricReads_thenEngineConnectionFailedExceptionThrown() {
        RuntimeException connectionFailure = new RuntimeException(new ConnectException("Connection refused"));
        historicResponder = call -> {
            throw connectionFailure;
        };
        detailResponder = id -> {
            throw connectionFailure;
        };

        assertThatThrownBy(() -> service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(10)))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
        assertThatThrownBy(() -> service.getHistoricInstancesCount(null))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
        assertThatThrownBy(() -> service.getProcessInstanceById("pi-1"))
                .isInstanceOfSatisfying(EngineConnectionFailedException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(-1));
    }

    @Test
    @DisplayName("No selected engine returns empty, zero and null according to historic method policy")
    void givenNoSelectedEngine_whenHistoricReads_thenEmptyZeroNull() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThat(service.findAllHistoricInstances(new ProcessInstanceLoadContext())).isEmpty();
        assertThat(service.getHistoricInstancesCount(null)).isZero();
        assertThat(service.getProcessInstanceById("pi-1")).isNull();
        verifyNoInteractions(api, feignClientProvider);
    }

    @Test
    @DisplayName("Non-not-found remote errors propagate unchanged from detail")
    void givenRemoteBadRequest_whenGetProcessInstanceById_thenExceptionPropagated() {
        RemoteProcessEngineException failure = new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad request")
                .withResponseMessage("Invalid request");
        detailResponder = id -> {
            throw failure;
        };

        assertThatThrownBy(() -> service.getProcessInstanceById("pi-1")).isSameAs(failure);
    }

    @Test
    @DisplayName("Null response, body and data are handled safely for historic reads")
    void givenNullBodyAndNullData_whenHistoricReads_thenSafeDefaults() {
        when(api.queryHistoricProcessInstances(any(), any(), any(), any(), any())).thenReturn(null);
        assertThat(service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(1))).isEmpty();
        assertThat(service.getHistoricInstancesCount(null)).isZero();

        when(api.queryHistoricProcessInstances(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                ResponseEntity.ok(historicResponder.apply(historicCall(invocation))));
        historicResponder = call -> null;
        assertThat(service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(1))).isEmpty();
        assertThat(service.getHistoricInstancesCount(null)).isZero();

        historicResponder = call -> {
            FlowableDataResponse<FlowableHistoricProcessInstance> response = historicPage(List.of(), 0);
            response.setData(null);
            return response;
        };
        assertThat(service.findAllHistoricInstances(new ProcessInstanceLoadContext())).isEmpty();

        detailResponder = id -> ResponseEntity.ok(null);
        assertThat(service.getProcessInstanceById("pi-1")).isNull();
    }

    @Test
    @DisplayName("Running suspended lookup is chunked into requests of at most 500 ids")
    void givenManyRunningRows_whenFindAllHistoricInstances_thenSuspendedLookupChunkedBy500() {
        List<FlowableHistoricProcessInstance> rows = IntStream.range(0, 1001)
                .mapToObj(index -> historic("id-" + index, "running", "invoice:1:abc"))
                .toList();
        historicResponder = call -> historicPage(rows, 1001);
        runtimeResponder = call -> runtimePage(call.request().getProcessInstanceIds().stream()
                .map(FlowableHistoricProcessInstanceServiceImplTest::runtimeInstance)
                .toList(), call.request().getProcessInstanceIds().size());

        List<ProcessInstanceData> result = service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(result).hasSize(1001);
        assertThat(result).allSatisfy(row -> assertThat(row.getSuspended()).isTrue());
        assertThat(runtimeCalls).hasSize(3);
        assertThat(runtimeCalls.get(0).request().getProcessInstanceIds()).hasSize(500);
        assertThat(runtimeCalls.get(1).request().getProcessInstanceIds()).hasSize(500);
        assertThat(runtimeCalls.get(2).request().getProcessInstanceIds()).hasSize(1);
        assertThat(runtimeCalls).allSatisfy(call -> {
            assertThat(call.request().getSuspended()).isTrue();
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(call.request().getProcessInstanceIds().size());
            assertThat(call.size()).isLessThanOrEqualTo(500);
        });
    }

    @Test
    @DisplayName("Detail falls back to process definition lookup when definition id parsing fails")
    void givenUnparseableDefinitionId_whenGetProcessInstanceById_thenDefinitionLookupFillsKeyAndVersion() {
        FlowableHistoricProcessInstance row = historic("pi-1", "completed", "bare-definition-id");
        detailResponder = id -> ResponseEntity.ok(row);
        FlowableProcessDefinition definition = new FlowableProcessDefinition();
        definition.setId("bare-definition-id");
        definition.setKey("invoice");
        definition.setVersion(7);
        definitionResponder = id -> ResponseEntity.ok(definition);

        ProcessInstanceData result = service.getProcessInstanceById("pi-1");

        assertThat(result).isNotNull();
        assertThat(result.getProcessDefinitionKey()).isEqualTo("invoice");
        assertThat(result.getProcessDefinitionVersion()).isEqualTo(7);
        assertThat(definitionCalls).containsExactly("bare-definition-id");
    }

    @Test
    @DisplayName("Detail keeps null key/version and returns instance when definition lookup fails or is not found")
    void givenDefinitionLookupFailure_whenGetProcessInstanceById_thenInstanceReturnedWithNullKeyAndVersion() {
        FlowableHistoricProcessInstance row = historic("pi-1", "completed", "bare-definition-id");
        detailResponder = id -> ResponseEntity.ok(row);
        definitionResponder = id -> {
            throw new RemoteProcessEngineException("missing")
                    .withEngineExceptionType("Not found")
                    .withResponseMessage("Could not find a process definition with id 'bare-definition-id'.");
        };

        ProcessInstanceData result = service.getProcessInstanceById("pi-1");

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("pi-1");
        assertThat(result.getProcessDefinitionId()).isEqualTo("bare-definition-id");
        assertThat(result.getProcessDefinitionKey()).isNull();
        assertThat(result.getProcessDefinitionVersion()).isNull();
        assertThat(definitionCalls).containsExactly("bare-definition-id");
    }

    @Test
    @DisplayName("URL with withIncidents=true returns empty list and zero count when no deadletter jobs exist")
    void givenWithIncidentsUrlParam_whenHistoricListAndCount_thenEmptyZero() {
        ProcessInstanceFilter filter = filterFromUrl(QueryParameters.simple(Map.of(
                HAS_INCIDENTS_FILTER_PARAM, "true",
                "mode", ProcessInstanceViewMode.ACTIVE.getId())));
        stubEmptyDeadletterJobs();

        assertThat(service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10))).isEmpty();
        assertThat(service.getHistoricInstancesCount(filter)).isZero();
        assertThat(historicCalls).isEmpty();
    }

    @Test
    @DisplayName("URL-driven id, businessKey, state, withIncidents and date filters map to Flowable body")
    void givenUrlDrivenHistoricFilters_whenFindAllHistoricInstances_thenQueryBodyMapped() {
        ProcessInstanceFilter filter = filterFromUrl(QueryParameters.simple(Map.of(
                "mode", ProcessInstanceViewMode.ALL.getId(),
                INSTANCE_ID_FILTER_PARAM, "pi-1",
                BUSINESS_KEY_FILTER_PARAM, "BK-1",
                STATE_FILTER_PARAM, ProcessInstanceState.COMPLETED.getId(),
                STARTED_AFTER_FILTER_PARAM, "2024-01-01T10:00:00",
                STARTED_BEFORE_FILTER_PARAM, "2024-01-02T10:00:00",
                END_AFTER_FILTER_PARAM, "2024-01-03T10:00:00",
                END_BEFORE_FILTER_PARAM, "2024-01-04T10:00:00")));

        service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));

        assertThat(historicCalls).singleElement().satisfies(call -> {
            FlowableHistoricProcessInstanceQueryRequest request = call.request();
            assertThat(request.getProcessInstanceId()).isEqualTo("pi-1");
            assertThat(request.getProcessBusinessKeyLike()).isEqualTo("%BK-1%");
            assertThat(request.getFinished()).isTrue();
            assertThat(request.getStartedAfter()).isEqualTo("2024-01-01T10:00:00Z");
            assertThat(request.getStartedBefore()).isEqualTo("2024-01-02T10:00:00Z");
            assertThat(request.getFinishedAfter()).isEqualTo("2024-01-03T10:00:00Z");
            assertThat(request.getFinishedBefore()).isEqualTo("2024-01-04T10:00:00Z");
        });
    }

    @ParameterizedTest
    @MethodSource("urlModeCombinations")
    @DisplayName("URL mode and state combinations never throw and map finished/emulation appropriately")
    void givenUrlModeAndStateCombination_whenHistoricListAndCount_thenNoExceptionAndExpectedQuery(
            String mode, String state, Boolean expectedFinished, boolean emulated) {
        Map<String, String> params = new java.util.HashMap<>();
        params.put("mode", mode);
        if (state != null) {
            params.put(STATE_FILTER_PARAM, state);
        }
        ProcessInstanceFilter filter = filterFromUrl(QueryParameters.simple(params));

        List<ProcessInstanceData> result = service.findAllHistoricInstances(new ProcessInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10));
        long count = service.getHistoricInstancesCount(filter);

        assertThat(result).isEmpty();
        assertThat(count).isZero();
        assertThat(historicCalls).isNotEmpty();
        assertThat(historicCalls).allSatisfy(call -> {
            assertThat(call.request().getFinished()).isEqualTo(expectedFinished);
            if (emulated) {
                assertThat(call.size()).isIn(10, 500);
            }
        });
    }

    static Stream<Arguments> urlModeCombinations() {
        return Stream.of(
                Arguments.of(ProcessInstanceViewMode.ACTIVE.getId(),
                        ProcessInstanceState.SUSPENDED.getId(), Boolean.FALSE, true),
                Arguments.of(ProcessInstanceViewMode.ACTIVE.getId(),
                        ProcessInstanceState.ACTIVE.getId(), Boolean.FALSE, true),
                Arguments.of(ProcessInstanceViewMode.ALL.getId(),
                        ProcessInstanceState.ACTIVE.getId(), Boolean.FALSE, true),
                Arguments.of(ProcessInstanceViewMode.ALL.getId(),
                        ProcessInstanceState.SUSPENDED.getId(), Boolean.FALSE, true),
                Arguments.of(ProcessInstanceViewMode.ALL.getId(),
                        ProcessInstanceState.COMPLETED.getId(), Boolean.TRUE, false),
                Arguments.of(ProcessInstanceViewMode.COMPLETED.getId(),
                        null, Boolean.TRUE, false)
        );
    }

    private static ProcessInstanceFilter filterFromUrl(QueryParameters queryParameters) {
        ProcessInstanceFilter filter = new ProcessInstanceFilter();
        filter.setUnfinished(true);

        ProcessInstanceViewMode mode = getSingleParam(queryParameters, "mode", ProcessInstanceViewMode::fromId);
        if (mode == ProcessInstanceViewMode.ALL) {
            filter.setUnfinished(null);
        } else if (mode == ProcessInstanceViewMode.COMPLETED) {
            filter.setState(ProcessInstanceState.COMPLETED);
            filter.setUnfinished(null);
        }

        if (mode != ProcessInstanceViewMode.COMPLETED) {
            ProcessInstanceState state = getSingleParam(queryParameters, STATE_FILTER_PARAM,
                    ProcessInstanceState::fromId);
            filter.setState(state);
        }
        filter.setProcessInstanceId(getStringParam(queryParameters, INSTANCE_ID_FILTER_PARAM));
        filter.setBusinessKeyLike(getStringParam(queryParameters, BUSINESS_KEY_FILTER_PARAM));

        Boolean withIncidents = getBooleanParam(queryParameters, HAS_INCIDENTS_FILTER_PARAM);
        if (withIncidents != null) {
            filter.setWithIncidents(withIncidents);
        }

        LocalDateTime startedAfter = getLocalDateTimeParam(queryParameters, STARTED_AFTER_FILTER_PARAM);
        if (startedAfter != null) {
            filter.setStartTimeAfter(startedAfter.atOffset(ZoneOffset.UTC));
        }
        LocalDateTime startedBefore = getLocalDateTimeParam(queryParameters, STARTED_BEFORE_FILTER_PARAM);
        if (startedBefore != null) {
            filter.setStartTimeBefore(startedBefore.atOffset(ZoneOffset.UTC));
        }
        LocalDateTime endAfter = getLocalDateTimeParam(queryParameters, END_AFTER_FILTER_PARAM);
        if (endAfter != null) {
            filter.setEndTimeAfter(endAfter.atOffset(ZoneOffset.UTC));
        }
        LocalDateTime endBefore = getLocalDateTimeParam(queryParameters, END_BEFORE_FILTER_PARAM);
        if (endBefore != null) {
            filter.setEndTimeBefore(endBefore.atOffset(ZoneOffset.UTC));
        }
        return filter;
    }

    private static ProcessInstanceData mapForTest(FlowableHistoricProcessInstance source, boolean suspended) {
        ProcessInstanceData target = new ProcessInstanceData();
        target.setId(source.getId());
        target.setInstanceId(source.getId());
        target.setBusinessKey(source.getBusinessKey());
        target.setProcessDefinitionId(source.getProcessDefinitionId());
        target.setProcessDefinitionKey(keyFromId(source.getProcessDefinitionId()));
        target.setProcessDefinitionVersion(versionFromId(source.getProcessDefinitionId()));
        target.setProcessDefinitionName(source.getProcessDefinitionName());
        target.setSuperProcessInstanceId(source.getSuperProcessInstanceId());
        target.setTenantId(source.getTenantId());
        target.setDeleteReason(source.getDeleteReason());
        target.setSuspended(suspended);
        target.setHasIncidents(false);
        target.setComplete(isComplete(source));
        target.setStartTime(parseDate(source.getStartTime()));
        target.setEndTime(parseDate(source.getEndTime()));
        return target;
    }

    private static boolean isComplete(FlowableHistoricProcessInstance source) {
        if ("completed".equalsIgnoreCase(source.getState())
                || "cancelled".equalsIgnoreCase(source.getState())) {
            return true;
        }
        if ("running".equalsIgnoreCase(source.getState())) {
            return false;
        }
        return parseDate(source.getEndTime()) != null;
    }

    private static OffsetDateTime parseDate(String value) {
        return value == null || value.isBlank() ? null : OffsetDateTime.parse(value);
    }

    private static String keyFromId(String id) {
        if (id == null) {
            return null;
        }
        String[] parts = id.split(":", -1);
        if (parts.length < 3) {
            return null;
        }
        try {
            Integer.parseInt(parts[parts.length - 2]);
        } catch (NumberFormatException e) {
            return null;
        }
        return String.join(":", Arrays.copyOf(parts, parts.length - 2));
    }

    private static Integer versionFromId(String id) {
        if (id == null) {
            return null;
        }
        String[] parts = id.split(":", -1);
        if (parts.length < 3) {
            return null;
        }
        try {
            return Integer.parseInt(parts[parts.length - 2]);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static FlowableDataResponse<FlowableHistoricProcessInstance> historicPage(
            List<FlowableHistoricProcessInstance> rows, long total) {
        FlowableDataResponse<FlowableHistoricProcessInstance> response = new FlowableDataResponse<>();
        response.setData(rows);
        response.setTotal(total);
        response.setSize(rows.size());
        return response;
    }

    private static FlowableDataResponse<FlowableProcessInstance> runtimePage(
            List<FlowableProcessInstance> rows, long total) {
        FlowableDataResponse<FlowableProcessInstance> response = new FlowableDataResponse<>();
        response.setData(rows);
        response.setTotal(total);
        response.setSize(rows.size());
        return response;
    }

    private static List<FlowableHistoricProcessInstance> historicCompletedRows(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> historic("id-" + index, "completed", "invoice:1:abc"))
                .toList();
    }

    private static FlowableHistoricProcessInstance historic(String id, String state, String definitionId) {
        FlowableHistoricProcessInstance instance = new FlowableHistoricProcessInstance();
        instance.setId(id);
        instance.setProcessDefinitionId(definitionId);
        instance.setState(state);
        return instance;
    }

    private static FlowableProcessInstance runtimeInstance(String id) {
        FlowableProcessInstance instance = new FlowableProcessInstance();
        instance.setId(id);
        instance.setSuspended(true);
        return instance;
    }

    private static HistoricCall historicCall(InvocationOnMock invocation) {
        return new HistoricCall(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2),
                invocation.getArgument(3), invocation.getArgument(4));
    }

    private static RuntimeCall runtimeCall(InvocationOnMock invocation) {
        return new RuntimeCall(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2),
                invocation.getArgument(3), invocation.getArgument(4));
    }

    private record HistoricCall(FlowableHistoricProcessInstanceQueryRequest request, Integer start, Integer size,
                                String sort, String order) {
    }

    private record RuntimeCall(FlowableProcessInstanceQueryRequest request, Integer start, Integer size,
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
