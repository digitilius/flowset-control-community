/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.incident.impl;

import feign.FeignException;
import feign.Request;
import feign.RequestTemplate;
import feign.Response;
import io.flowset.control.dto.ActivityIncidentData;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.IncidentFilter;
import io.flowset.control.entity.incident.IncidentData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.mapper.FlowableIncidentMapper;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableJobResponse;
import io.flowset.control.restsupport.flowable.FlowableManagementApiClient;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.incident.IncidentLoadContext;
import io.jmix.core.Metadata;
import io.jmix.core.Sort;
import org.camunda.bpm.engine.runtime.Incident;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FlowableIncidentServiceImplTest {

    private final FlowableManagementApiClient api = mock(FlowableManagementApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);

    private FlowableIncidentMapper incidentMapper;
    private FlowableIncidentServiceImpl service;
    private BpmEngine engine;

    @BeforeEach
    void setUp() {
        Metadata metadata = mock(Metadata.class);
        when(metadata.create(IncidentData.class)).thenAnswer(invocation -> new IncidentData());
        incidentMapper = new FlowableIncidentMapper(metadata);

        engine = mock(BpmEngine.class);
        when(engine.getBaseUrl()).thenReturn("http://localhost:8080/process-api");
        when(engineService.getSelectedEngine()).thenReturn(engine);
        when(authenticator.createLockAwareAuthInterceptor(engine)).thenReturn(template -> {
        });
        when(feignClientProvider.createClient(any())).thenAnswer(invocation -> api);
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");

        stubEmptyDeadletterList();

        service = new FlowableIncidentServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, incidentMapper);
    }

    @Test
    @DisplayName("Server-side list maps deadletter jobs with paging and sort on createTime")
    void givenServerFilters_whenFindRuntimeIncidents_thenPagedSortedList() {
        stubDeadletterList(deadletterPage(List.of(
                deadletterJob("z", "pi-1", "invoice:1:def", "act-z", "2026-01-03T00:00:00.000+00:00"),
                deadletterJob("a", "pi-1", "invoice:1:def", "act-a", "2026-01-01T00:00:00.000+00:00")), 2));

        IncidentFilter filter = new IncidentFilter();
        filter.setProcessInstanceId("pi-1");

        List<IncidentData> incidents = service.findRuntimeIncidents(new IncidentLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(10)
                .setSort(Sort.by(Sort.Direction.DESC, "timestamp")));

        assertThat(incidents).extracting(IncidentData::getId).containsExactly("z", "a");
        verify(api).listDeadletterJobs(null, "pi-1", null, null, null, null, null, null, null, null,
                "tenant-a", null, 0, 10, "createTime", "desc");
    }

    @Test
    @DisplayName("Activity id filter is applied client-side after loading all deadletter pages")
    void givenActivityFilter_whenFindRuntimeIncidents_thenOnlyMatchingActivity() {
        stubDeadletterList(deadletterPage(List.of(
                deadletterJob("i1", "pi", "invoice:1:d", "keep-me", "2026-01-01T00:00:00.000+00:00"),
                deadletterJob("i2", "pi", "invoice:1:d", "drop-me", "2026-01-02T00:00:00.000+00:00")), 2));

        IncidentFilter filter = new IncidentFilter();
        filter.setActivityId("keep-me");

        List<IncidentData> incidents = service.findRuntimeIncidents(new IncidentLoadContext().setFilter(filter));

        assertThat(incidents).hasSize(1);
        assertThat(incidents.getFirst().getActivityId()).isEqualTo("keep-me");
    }

    @Test
    @DisplayName("Message like filter is emulated client-side")
    void givenMessageLikeFilter_whenGetRuntimeIncidentCount_thenFilteredCount() {
        stubDeadletterList(deadletterPage(List.of(
                deadletterJob("i1", "pi", "invoice:1:d", "a", "2026-01-01T00:00:00.000+00:00", "NullPointer"),
                deadletterJob("i2", "pi", "invoice:1:d", "a", "2026-01-02T00:00:00.000+00:00", "Other")), 2));

        IncidentFilter filter = new IncidentFilter();
        filter.setIncidentMessageLike("pointer");

        assertThat(service.getRuntimeIncidentCount(filter)).isEqualTo(1);
    }

    @Test
    @DisplayName("Process definition key filter uses key parsed from process definition id")
    void givenDefinitionKeyFilter_whenFindRuntimeIncidents_thenMatchingRowsOnly() {
        stubDeadletterList(deadletterPage(List.of(
                deadletterJob("i1", "pi", "invoice:1:deploy", "a", "2026-01-01T00:00:00.000+00:00"),
                deadletterJob("i2", "pi", "order:2:deploy", "a", "2026-01-02T00:00:00.000+00:00")), 2));

        IncidentFilter filter = new IncidentFilter();
        filter.setProcessDefinitionKey("invoice");

        List<IncidentData> incidents = service.findRuntimeIncidents(new IncidentLoadContext().setFilter(filter));

        assertThat(incidents).extracting(IncidentData::getId).containsExactly("i1");
    }

    @Test
    @DisplayName("External task incident type filter yields no runtime incidents")
    void givenExternalTaskTypeFilter_whenFindRuntimeIncidents_thenEmpty() {
        stubDeadletterList(deadletterPage(deadletterJob("i1", "pi", "invoice:1:d", "a",
                "2026-01-01T00:00:00.000+00:00"), 1));

        IncidentFilter filter = new IncidentFilter();
        filter.setIncidentType(Incident.EXTERNAL_TASK_HANDLER_TYPE);

        assertThat(service.findRuntimeIncidents(new IncidentLoadContext().setFilter(filter))).isEmpty();
        assertThat(service.getRuntimeIncidentCount(filter)).isZero();
    }

    @Test
    @DisplayName("findRuntimeIncidentById returns mapped incident or null on 404")
    void givenDeadletterJobId_whenFindById_thenMappedOrNull() {
        FlowableJobResponse job = deadletterJob("job-9", "pi", "invoice:1:d", "act", "2026-01-01T00:00:00.000+00:00");
        when(api.getDeadletterJob("job-9")).thenReturn(ResponseEntity.ok(job));
        when(api.getDeadletterJob("missing")).thenThrow(notFound());

        assertThat(service.findRuntimeIncidentById("job-9").getConfiguration()).isEqualTo("job-9");
        assertThat(service.findRuntimeIncidentById("missing")).isNull();
    }

    @Test
    @DisplayName("Activity incident counts group deadletter jobs by element id")
    void givenProcessInstance_whenFindRuntimeIncidentsByPi_thenGroupedCounts() {
        stubDeadletterList(deadletterPage(List.of(
                deadletterJob("i1", "pi-1", "invoice:1:d", "taskA", "2026-01-01T00:00:00.000+00:00"),
                deadletterJob("i2", "pi-1", "invoice:1:d", "taskA", "2026-01-02T00:00:00.000+00:00"),
                deadletterJob("i3", "pi-1", "invoice:1:d", "taskB", "2026-01-03T00:00:00.000+00:00")), 3));

        List<ActivityIncidentData> grouped = service.findRuntimeIncidents("pi-1");

        assertThat(grouped)
                .anySatisfy(row -> {
                    assertThat(row.getElementId()).isEqualTo("taskA");
                    assertThat(row.getIncidentCount()).isEqualTo(2);
                })
                .anySatisfy(row -> {
                    assertThat(row.getElementId()).isEqualTo("taskB");
                    assertThat(row.getIncidentCount()).isEqualTo(1);
                });
    }

    @Test
    @DisplayName("Historic incident APIs always return empty results on Flowable")
    void whenHistoricCalls_thenEmpty() {
        assertThat(service.findHistoricIncidents(new IncidentLoadContext())).isEmpty();
        assertThat(service.getHistoricIncidentCount(new IncidentFilter())).isZero();
        assertThat(service.findHistoricIncidentById("any")).isNull();
    }

    @Test
    @DisplayName("Connection errors while loading incidents throw EngineConnectionFailedException")
    void givenConnectionError_whenFindRuntimeIncidents_thenEngineConnectionFailed() {
        when(api.listDeadletterJobs(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any()))
                .thenThrow(new RuntimeException(new ConnectException("refused")));

        assertThatThrownBy(() -> service.findRuntimeIncidents(new IncidentLoadContext()))
                .isInstanceOf(EngineConnectionFailedException.class);
    }

    @Test
    @DisplayName("Timestamp after/before filters are emulated using incident timestamp")
    void givenTimestampWindow_whenFindRuntimeIncidents_thenFiltered() {
        OffsetDateTime middle = OffsetDateTime.parse("2026-02-01T12:00:00Z");
        stubDeadletterList(deadletterPage(List.of(
                deadletterJob("early", "pi", "invoice:1:d", "a", "2026-01-01T00:00:00.000+00:00"),
                deadletterJob("late", "pi", "invoice:1:d", "a", "2026-03-01T00:00:00.000+00:00")), 2));

        IncidentFilter filter = new IncidentFilter();
        filter.setIncidentTimestampAfter(middle);

        List<IncidentData> incidents = service.findRuntimeIncidents(new IncidentLoadContext().setFilter(filter));

        assertThat(incidents).extracting(IncidentData::getId).containsExactly("late");
    }

    private void stubEmptyDeadletterList() {
        stubDeadletterList(deadletterPage(List.of(), 0));
    }

    private void stubDeadletterList(FlowableDataResponse<FlowableJobResponse> page) {
        when(api.listDeadletterJobs(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any())).thenReturn(ResponseEntity.ok(page));
    }

    private static FlowableDataResponse<FlowableJobResponse> deadletterPage(FlowableJobResponse job, long total) {
        return deadletterPage(List.of(job), total);
    }

    private static FlowableDataResponse<FlowableJobResponse> deadletterPage(List<FlowableJobResponse> jobs, long total) {
        FlowableDataResponse<FlowableJobResponse> page = new FlowableDataResponse<>();
        page.setData(jobs);
        page.setTotal(total);
        page.setStart(0);
        page.setSize(jobs.size());
        return page;
    }

    private static FlowableJobResponse deadletterJob(String id, String processInstanceId, String processDefinitionId,
                                                     String elementId, String createTime) {
        return deadletterJob(id, processInstanceId, processDefinitionId, elementId, createTime, "failed");
    }

    private static FlowableJobResponse deadletterJob(String id, String processInstanceId, String processDefinitionId,
                                                     String elementId, String createTime, String message) {
        FlowableJobResponse job = new FlowableJobResponse();
        job.setId(id);
        job.setProcessInstanceId(processInstanceId);
        job.setProcessDefinitionId(processDefinitionId);
        job.setElementId(elementId);
        job.setCreateTime(createTime);
        job.setExceptionMessage(message);
        return job;
    }

    private static FeignException notFound() {
        Request request = Request.create(Request.HttpMethod.GET, "/management/deadletter-jobs/x",
                java.util.Map.of(), null, StandardCharsets.UTF_8, new RequestTemplate());
        return FeignException.errorStatus("getDeadletterJob",
                Response.builder().status(404).reason("Not Found").request(request).build());
    }
}