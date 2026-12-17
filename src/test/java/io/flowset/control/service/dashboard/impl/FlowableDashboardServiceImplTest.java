/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.dashboard.impl;

import io.flowset.control.entity.ProcessExecutionGraphEntry;
import io.flowset.control.entity.dashboard.ProcessDefinitionStatistics;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.processdefinition.ProcessDefinitionData;
import io.flowset.control.mapper.FlowableProcessDefinitionMapper;
import io.flowset.control.property.UiProperties;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableHistoricProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableJobResponse;
import io.flowset.control.restsupport.flowable.FlowableManagementApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessDefinition;
import io.flowset.control.restsupport.flowable.FlowableProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableTask;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.jmix.core.Metadata;
import org.camunda.bpm.engine.runtime.Incident;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FlowableDashboardServiceImplTest {

    private final FlowableProcessApiClient processApi = mock(FlowableProcessApiClient.class);
    private final FlowableManagementApiClient managementApi = mock(FlowableManagementApiClient.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final UiProperties uiProperties = mock(UiProperties.class);
    private final FlowableProcessDefinitionMapper definitionMapper = mock(FlowableProcessDefinitionMapper.class);

    private FlowableDashboardServiceImpl service;
    private BpmEngine engine;

    @BeforeEach
    void setUp() {
        Metadata metadata = mock(Metadata.class);
        when(metadata.create(ProcessExecutionGraphEntry.class)).thenAnswer(invocation -> new ProcessExecutionGraphEntry());
        when(metadata.create(ProcessDefinitionStatistics.class)).thenAnswer(invocation -> new ProcessDefinitionStatistics());
        when(metadata.create(io.flowset.control.entity.dashboard.IncidentStatistics.class))
                .thenAnswer(invocation -> new io.flowset.control.entity.dashboard.IncidentStatistics());

        engine = mock(BpmEngine.class);
        when(engine.getBaseUrl()).thenReturn("http://localhost:8080/process-api");
        when(authenticator.createLockAwareAuthInterceptor(engine)).thenReturn(template -> {
        });
        when(feignClientProvider.createClient(any())).thenAnswer(invocation -> {
            FeignClientCreationContext<?> context = invocation.getArgument(0);
            Class<?> clientClass = context.getClientClass();
            if (clientClass == FlowableManagementApiClient.class) {
                return managementApi;
            }
            return processApi;
        });
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        when(uiProperties.getRecentActivityDays()).thenReturn(7);
        when(uiProperties.getRecentActivityMaxResults()).thenReturn(500);

        service = new FlowableDashboardServiceImpl(metadata, feignClientProvider, definitionMapper, uiProperties,
                tenantProvider, authenticator, new FlowableFeignErrorDecoder());

        stubEmptyDashboardApis();
    }

    @Test
    @DisplayName("Count endpoints use size=1 and return total from the response")
    void givenTotals_whenCountMethods_thenReturnEngineTotals() {
        stubCountTotals();

        assertThat(service.getUserTasksCount(engine)).isEqualTo(11);
        assertThat(service.getDeployedProcessesCount(engine)).isEqualTo(5);
        assertThat(service.getRunningProcessCount(engine)).isEqualTo(3);
        assertThat(service.getSuspendedProcessCount(engine)).isEqualTo(2);
    }

    @Test
    @DisplayName("Running instances with incidents counts distinct deadletter process instance ids")
    void givenDeadletterJobs_whenGetRunningInstancesWithIncidentsCount_thenDistinctProcessInstances() {
        FlowableJobResponse jobA = deadletterJob("job-1", "invoice:1:aaa");
        jobA.setProcessInstanceId("pi-1");
        FlowableJobResponse jobB = deadletterJob("job-2", "invoice:1:aaa");
        jobB.setProcessInstanceId("pi-1");
        FlowableJobResponse jobC = deadletterJob("job-3", "order:2:bbb");
        jobC.setProcessInstanceId("pi-2");

        when(managementApi.listDeadletterJobs(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                eq("tenant-a"), any(), eq(0), eq(500), any(), any()))
                .thenReturn(ResponseEntity.ok(deadletterPage(List.of(jobA, jobB, jobC), 3)));

        assertThat(service.getRunningInstancesWithIncidentsCount(engine)).isEqualTo(2);
    }

    @Test
    @DisplayName("Process definition statistics groups deadletter jobs and caches definition lookup")
    void givenDeadletterJobs_whenGetProcessDefinitionStatistics_thenGroupedWithSingleDefinitionFetch() {
        FlowableJobResponse jobA = deadletterJob("job-1", "invoice:1:aaa");
        FlowableJobResponse jobB = deadletterJob("job-2", "invoice:1:aaa");
        FlowableJobResponse jobC = deadletterJob("job-3", "order:2:bbb");

        when(managementApi.listDeadletterJobs(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                eq("tenant-a"), any(), eq(0), eq(500), any(), any()))
                .thenReturn(ResponseEntity.ok(deadletterPage(List.of(jobA, jobB, jobC), 3)));

        FlowableProcessInstance instance = runtimeInstance("pi-1", "invoice:1:aaa");
        when(processApi.queryProcessInstances(any(), eq(0), eq(500), any(), any()))
                .thenReturn(ResponseEntity.ok(runtimePage(List.of(instance), 1)));

        when(definitionMapper.toProcessDefinitionData(any())).thenAnswer(invocation -> {
            FlowableProcessDefinition source = invocation.getArgument(0);
            ProcessDefinitionData data = new ProcessDefinitionData();
            data.setId(source.getId());
            data.setProcessDefinitionId(source.getId());
            data.setKey(source.getKey());
            data.setName(source.getName());
            return data;
        });
        when(processApi.getProcessDefinition("invoice:1:aaa")).thenReturn(
                ResponseEntity.ok(definition("invoice:1:aaa", "invoice")));
        when(processApi.getProcessDefinition("order:2:bbb")).thenReturn(
                ResponseEntity.ok(definition("order:2:bbb", "order")));

        List<ProcessDefinitionStatistics> statistics = service.getProcessDefinitionStatistics(engine);

        assertThat(statistics).hasSize(2);
        ProcessDefinitionStatistics invoiceStats = statistics.stream()
                .filter(item -> "invoice:1:aaa".equals(item.getProcessDefinitionId()))
                .findFirst()
                .orElseThrow();
        assertThat(invoiceStats.getFailedJobCount()).isEqualTo(2);
        assertThat(invoiceStats.getInstanceCount()).isEqualTo(1);
        assertThat(invoiceStats.getIncidents()).singleElement()
                .satisfies(incident -> {
                    assertThat(incident.getIncidentType()).isEqualTo(Incident.FAILED_JOB_HANDLER_TYPE);
                    assertThat(incident.getIncidentCount()).isEqualTo(2);
                });
        assertThat(invoiceStats.getProcessDefinition()).isNotNull();
        assertThat(invoiceStats.getProcessDefinition().getKey()).isEqualTo("invoice");

        verify(processApi, times(1)).getProcessDefinition("invoice:1:aaa");
        verify(processApi, times(1)).getProcessDefinition("order:2:bbb");
    }

    @Test
    @DisplayName("Deadletter paging stops at cap when the engine reports more jobs")
    void givenManyDeadletterJobs_whenGetProcessDefinitionStatistics_thenCapHonored() {
        AtomicInteger startCaptor = new AtomicInteger();
        when(managementApi.listDeadletterJobs(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                eq("tenant-a"), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    int start = invocation.getArgument(12);
                    startCaptor.set(start);
                    if (start == 0) {
                        return ResponseEntity.ok(deadletterPage(
                                List.of(deadletterJob("1", "invoice:1:a"), deadletterJob("2", "invoice:1:a")), 5000));
                    }
                    return ResponseEntity.ok(deadletterPage(List.of(), 5000));
                });
        when(processApi.queryProcessInstances(any(), eq(0), eq(500), any(), any()))
                .thenReturn(ResponseEntity.ok(runtimePage(List.of(), 0)));
        when(processApi.getProcessDefinition("invoice:1:a"))
                .thenReturn(ResponseEntity.ok(definition("invoice:1:a", "invoice")));
        when(definitionMapper.toProcessDefinitionData(any())).thenReturn(new ProcessDefinitionData());

        List<ProcessDefinitionStatistics> statistics = service.getProcessDefinitionStatistics(engine);

        assertThat(statistics).hasSize(1);
        assertThat(statistics.getFirst().getFailedJobCount()).isEqualTo(2);
        assertThat(startCaptor.get()).isZero();
    }

    @Test
    @DisplayName("Recent activity builds daily started and completed counts")
    void givenHistoricRows_whenGetRecentActivityStatistics_thenDailyEntriesReturned() {
        String today = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC)
                .withHour(12).withMinute(0).withSecond(0).withNano(0)
                .format(io.flowset.control.restsupport.flowable.FlowableDateFormats.OFFSET_DATE_TIME);
        FlowableHistoricProcessInstance started = new FlowableHistoricProcessInstance();
        started.setStartTime(today);
        FlowableHistoricProcessInstance completed = new FlowableHistoricProcessInstance();
        completed.setEndTime(today);

        when(processApi.queryHistoricProcessInstances(any(), eq(0), eq(500), any(), any()))
                .thenReturn(ResponseEntity.ok(historicPage(List.of(started))))
                .thenReturn(ResponseEntity.ok(historicPage(List.of(completed))));

        List<ProcessExecutionGraphEntry> entries = service.getRecentActivityStatistics(engine);

        assertThat(entries).isNotEmpty();
        assertThat(entries.stream().mapToLong(ProcessExecutionGraphEntry::getStartedInstancesCount).sum()).isEqualTo(1);
        assertThat(entries.stream().mapToLong(ProcessExecutionGraphEntry::getCompletedInstancesCount).sum()).isEqualTo(1);
    }

    @Test
    @DisplayName("Empty engine responses yield zero counts and empty statistics")
    void givenEmptyResponses_whenDashboardMethods_thenZerosAndEmptyLists() {
        assertThat(service.getUserTasksCount(engine)).isZero();
        assertThat(service.getDeployedProcessesCount(engine)).isZero();
        assertThat(service.getRunningProcessCount(engine)).isZero();
        assertThat(service.getSuspendedProcessCount(engine)).isZero();
        assertThat(service.getProcessDefinitionStatistics(engine)).isEmpty();
        assertThat(service.getRecentActivityStatistics(engine)).isNotEmpty();
    }

    protected void stubEmptyDashboardApis() {
        when(processApi.queryTasks(any(), any(), any(), any(), any()))
                .thenReturn(ResponseEntity.ok(taskPage(List.of(), 0)));
        when(processApi.listProcessDefinitions(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any()))
                .thenReturn(ResponseEntity.ok(definitionPage(List.of(), 0)));
        when(processApi.queryProcessInstances(any(), any(), any(), any(), any()))
                .thenReturn(ResponseEntity.ok(runtimePage(List.of(), 0)));
        when(managementApi.listDeadletterJobs(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any()))
                .thenReturn(ResponseEntity.ok(deadletterPage(List.of(), 0)));
        when(processApi.queryHistoricProcessInstances(any(), any(), any(), any(), any()))
                .thenReturn(ResponseEntity.ok(historicPage(List.of())));
    }

    protected void stubCountTotals() {
        when(processApi.queryTasks(any(), eq(0), eq(1), any(), any()))
                .thenReturn(ResponseEntity.ok(taskPage(List.of(), 11)));
        when(processApi.listProcessDefinitions(eq(0), eq(1), any(), any(), any(), any(), any(), any(), any(), any(),
                eq(true), eq("tenant-a")))
                .thenReturn(ResponseEntity.ok(definitionPage(List.of(), 5)));
        when(processApi.queryProcessInstances(any(), eq(0), eq(1), any(), any()))
                .thenReturn(ResponseEntity.ok(runtimePage(List.of(), 3)))
                .thenReturn(ResponseEntity.ok(runtimePage(List.of(), 2)));
    }

    protected FlowableJobResponse deadletterJob(String id, String processDefinitionId) {
        FlowableJobResponse job = new FlowableJobResponse();
        job.setId(id);
        job.setProcessDefinitionId(processDefinitionId);
        return job;
    }

    protected FlowableProcessDefinition definition(String id, String key) {
        FlowableProcessDefinition definition = new FlowableProcessDefinition();
        definition.setId(id);
        definition.setKey(key);
        return definition;
    }

    protected FlowableProcessInstance runtimeInstance(String id, String processDefinitionId) {
        FlowableProcessInstance instance = new FlowableProcessInstance();
        instance.setId(id);
        instance.setProcessDefinitionId(processDefinitionId);
        return instance;
    }

    protected FlowableDataResponse<FlowableJobResponse> deadletterPage(List<FlowableJobResponse> data, long total) {
        FlowableDataResponse<FlowableJobResponse> page = new FlowableDataResponse<>();
        page.setData(data);
        page.setTotal(total);
        return page;
    }

    protected FlowableDataResponse<FlowableProcessInstance> runtimePage(List<FlowableProcessInstance> data, long total) {
        FlowableDataResponse<FlowableProcessInstance> page = new FlowableDataResponse<>();
        page.setData(data);
        page.setTotal(total);
        return page;
    }

    protected FlowableDataResponse<FlowableProcessDefinition> definitionPage(List<FlowableProcessDefinition> data,
                                                                             long total) {
        FlowableDataResponse<FlowableProcessDefinition> page = new FlowableDataResponse<>();
        page.setData(data);
        page.setTotal(total);
        return page;
    }

    protected FlowableDataResponse<FlowableTask> taskPage(List<FlowableTask> data, long total) {
        FlowableDataResponse<FlowableTask> page = new FlowableDataResponse<>();
        page.setData(data);
        page.setTotal(total);
        return page;
    }

    protected FlowableDataResponse<FlowableHistoricProcessInstance> historicPage(
            List<FlowableHistoricProcessInstance> data) {
        FlowableDataResponse<FlowableHistoricProcessInstance> page = new FlowableDataResponse<>();
        page.setData(data);
        page.setTotal(data.size());
        return page;
    }
}