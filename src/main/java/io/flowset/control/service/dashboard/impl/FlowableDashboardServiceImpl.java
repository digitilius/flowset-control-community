/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.dashboard.impl;

import feign.FeignException;
import feign.utils.ExceptionUtils;
import io.jmix.core.Metadata;
import io.flowset.control.entity.ProcessExecutionGraphEntry;
import io.flowset.control.entity.dashboard.IncidentStatistics;
import io.flowset.control.entity.dashboard.ProcessDefinitionStatistics;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.processdefinition.ProcessDefinitionData;
import io.flowset.control.mapper.FlowableProcessDefinitionMapper;
import io.flowset.control.property.UiProperties;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableHistoricProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricProcessInstanceQueryRequest;
import io.flowset.control.restsupport.flowable.FlowableJobResponse;
import io.flowset.control.restsupport.flowable.FlowableManagementApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessDefinition;
import io.flowset.control.restsupport.flowable.FlowableProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableProcessInstanceQueryRequest;
import io.flowset.control.restsupport.flowable.FlowableTask;
import io.flowset.control.restsupport.flowable.FlowableTaskQueryRequest;
import io.flowset.control.service.dashboard.DashboardService;
import io.flowset.control.service.engine.EngineServiceDelegate;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.camunda.bpm.engine.runtime.Incident;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static io.flowset.control.util.ExceptionUtils.isConnectionError;

/**
 * Flowable dashboard adapter. Counts use list endpoints with {@code size=1} and {@code total}; process-definition
 * statistics are built client-side from deadletter jobs and runtime process instances because Flowable exposes no
 * Camunda-style statistics API.
 */
@EngineServiceDelegate
@Service("control_FlowableDashboardService")
@Slf4j
public class FlowableDashboardServiceImpl implements DashboardService {

    protected static final int COUNT_PAGE_SIZE = 1;
    protected static final int UNPAGED_PAGE_SIZE = 500;
    protected static final int DEADLETTER_STATS_CAP = 1000;

    protected final Metadata metadata;
    protected final FeignClientProvider feignClientProvider;
    protected final FlowableProcessDefinitionMapper processDefinitionMapper;
    protected final UiProperties uiProperties;
    protected final EngineTenantProvider engineTenantProvider;
    protected final EngineAuthenticator engineAuthenticator;
    protected final FlowableFeignErrorDecoder errorDecoder;

    public FlowableDashboardServiceImpl(Metadata metadata,
                                        FeignClientProvider feignClientProvider,
                                        FlowableProcessDefinitionMapper processDefinitionMapper,
                                        UiProperties uiProperties,
                                        EngineTenantProvider engineTenantProvider,
                                        EngineAuthenticator engineAuthenticator,
                                        FlowableFeignErrorDecoder errorDecoder) {
        this.metadata = metadata;
        this.feignClientProvider = feignClientProvider;
        this.processDefinitionMapper = processDefinitionMapper;
        this.uiProperties = uiProperties;
        this.engineTenantProvider = engineTenantProvider;
        this.engineAuthenticator = engineAuthenticator;
        this.errorDecoder = errorDecoder;
    }

    @Override
    public List<ProcessExecutionGraphEntry> getRecentActivityStatistics(BpmEngine bpmEngine) {
        OffsetDateTime from = OffsetDateTime.now().minusDays(uiProperties.getRecentActivityDays()).with(LocalTime.MIN);
        OffsetDateTime to = OffsetDateTime.now();
        FlowableProcessApiClient client = createProcessClient(bpmEngine);

        List<FlowableHistoricProcessInstance> started = loadHistoricInstances(client, from, to, true, false);
        List<FlowableHistoricProcessInstance> finished = loadHistoricInstances(client, from, to, false, true);
        return createDailyStatistics(from, to, started, finished);
    }

    @Override
    public long getUserTasksCount(BpmEngine bpmEngine) {
        try {
            FlowableProcessApiClient client = createProcessClient(bpmEngine);
            FlowableTaskQueryRequest request = new FlowableTaskQueryRequest();
            applyTenant(request, engineTenantProvider.getCurrentUserTenantId());
            ResponseEntity<FlowableDataResponse<FlowableTask>> response = client.queryTasks(
                    request, 0, COUNT_PAGE_SIZE, null, null);
            return extractTotal(response);
        } catch (FeignException e) {
            return handleCountFailure(e, "user tasks");
        }
    }

    @Override
    public long getDeployedProcessesCount(BpmEngine bpmEngine) {
        try {
            FlowableProcessApiClient client = createProcessClient(bpmEngine);
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            ResponseEntity<FlowableDataResponse<FlowableProcessDefinition>> response = client.listProcessDefinitions(
                    0, COUNT_PAGE_SIZE, null, null, null, null, null, null, null, null, true, tenantId);
            return extractTotal(response);
        } catch (FeignException e) {
            return handleCountFailure(e, "deployed processes");
        }
    }

    @Override
    public long getRunningProcessCount(BpmEngine bpmEngine) {
        return countRuntimeInstances(bpmEngine, false);
    }

    @Override
    public long getSuspendedProcessCount(BpmEngine bpmEngine) {
        return countRuntimeInstances(bpmEngine, true);
    }

    @Override
    public long getRunningInstancesWithIncidentsCount(BpmEngine bpmEngine) {
        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableManagementApiClient managementClient = createManagementClient(bpmEngine);
            return loadDistinctDeadletterProcessInstanceIds(managementClient, tenantId).size();
        } catch (FeignException e) {
            return handleCountFailure(e, "running process instances with incidents");
        }
    }

    @Override
    public List<ProcessDefinitionStatistics> getProcessDefinitionStatistics(BpmEngine bpmEngine) {
        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableManagementApiClient managementClient = createManagementClient(bpmEngine);
            FlowableProcessApiClient processClient = createProcessClient(bpmEngine);

            Map<String, Long> failedJobsByDefinition = loadDeadletterCountsByDefinition(managementClient, tenantId);
            Map<String, Long> instancesByDefinition = loadRuntimeInstanceCountsByDefinition(processClient, tenantId);

            Set<String> definitionIds = new HashSet<>();
            definitionIds.addAll(failedJobsByDefinition.keySet());
            definitionIds.addAll(instancesByDefinition.keySet());

            Map<String, ProcessDefinitionData> definitionCache = new HashMap<>();
            List<ProcessDefinitionStatistics> statistics = new ArrayList<>();
            for (String definitionId : definitionIds) {
                long instances = instancesByDefinition.getOrDefault(definitionId, 0L);
                long failedJobs = failedJobsByDefinition.getOrDefault(definitionId, 0L);
                if (instances == 0 && failedJobs == 0) {
                    continue;
                }
                ProcessDefinitionData definition = resolveProcessDefinition(processClient, definitionCache, definitionId);
                if (definition == null) {
                    definition = metadata.create(ProcessDefinitionData.class);
                    definition.setId(definitionId);
                    definition.setProcessDefinitionId(definitionId);
                    populateDefinitionKey(definition);
                } else {
                    populateDefinitionKey(definition);
                }
                ProcessDefinitionStatistics item = metadata.create(ProcessDefinitionStatistics.class);
                item.setProcessDefinitionId(definitionId);
                item.setProcessDefinition(definition);
                item.setInstanceCount(instances > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) instances);
                item.setFailedJobCount(failedJobs > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) failedJobs);
                if (failedJobs > 0) {
                    IncidentStatistics incidentStatistics = metadata.create(IncidentStatistics.class);
                    incidentStatistics.setIncidentType(Incident.FAILED_JOB_HANDLER_TYPE);
                    incidentStatistics.setIncidentCount(
                            failedJobs > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) failedJobs);
                    item.setIncidents(List.of(incidentStatistics));
                }
                statistics.add(item);
            }
            return statistics;
        } catch (FeignException e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (isConnectionError(rootCause)) {
                log.error("Error while process definition statistics loading because of connection error: {}",
                        e.getMessage());
            } else {
                log.error("Error while process definition statistics loading: {}", e.getMessage());
            }
            return List.of();
        }
    }

    protected long countRuntimeInstances(BpmEngine bpmEngine, boolean suspended) {
        try {
            FlowableProcessApiClient client = createProcessClient(bpmEngine);
            FlowableProcessInstanceQueryRequest request = new FlowableProcessInstanceQueryRequest();
            request.setSuspended(suspended);
            applyTenant(request, engineTenantProvider.getCurrentUserTenantId());
            ResponseEntity<FlowableDataResponse<FlowableProcessInstance>> response = client.queryProcessInstances(
                    request, 0, COUNT_PAGE_SIZE, null, null);
            return extractTotal(response);
        } catch (FeignException e) {
            return handleCountFailure(e, suspended ? "suspended process instances" : "running process instances");
        }
    }

    protected Set<String> loadDistinctDeadletterProcessInstanceIds(FlowableManagementApiClient client,
                                                                   @Nullable String tenantId) {
        Set<String> processInstanceIds = new HashSet<>();
        int start = 0;
        int loaded = 0;
        while (loaded < DEADLETTER_STATS_CAP) {
            int pageSize = Math.min(UNPAGED_PAGE_SIZE, DEADLETTER_STATS_CAP - loaded);
            FlowableDataResponse<FlowableJobResponse> page = loadDeadletterPage(client, tenantId, start, pageSize);
            List<FlowableJobResponse> data = page.getData();
            if (data.isEmpty()) {
                break;
            }
            for (FlowableJobResponse job : data) {
                if (job == null || StringUtils.isBlank(job.getProcessInstanceId())) {
                    continue;
                }
                processInstanceIds.add(job.getProcessInstanceId());
            }
            loaded += data.size();
            if (loaded >= page.getTotal() || data.size() < pageSize) {
                break;
            }
            start += data.size();
        }
        return processInstanceIds;
    }

    protected Map<String, Long> loadDeadletterCountsByDefinition(FlowableManagementApiClient client,
                                                                 @Nullable String tenantId) {
        Map<String, Long> counts = new HashMap<>();
        int start = 0;
        int loaded = 0;
        while (loaded < DEADLETTER_STATS_CAP) {
            int pageSize = Math.min(UNPAGED_PAGE_SIZE, DEADLETTER_STATS_CAP - loaded);
            FlowableDataResponse<FlowableJobResponse> page = loadDeadletterPage(client, tenantId, start, pageSize);
            List<FlowableJobResponse> data = page.getData();
            if (data.isEmpty()) {
                break;
            }
            for (FlowableJobResponse job : data) {
                if (job == null || StringUtils.isBlank(job.getProcessDefinitionId())) {
                    continue;
                }
                counts.merge(job.getProcessDefinitionId(), 1L, Long::sum);
            }
            loaded += data.size();
            if (loaded >= page.getTotal() || data.size() < pageSize) {
                break;
            }
            start += data.size();
        }
        return counts;
    }

    protected Map<String, Long> loadRuntimeInstanceCountsByDefinition(FlowableProcessApiClient client,
                                                                      @Nullable String tenantId) {
        Map<String, Long> counts = new HashMap<>();
        int start = 0;
        while (true) {
            FlowableProcessInstanceQueryRequest request = new FlowableProcessInstanceQueryRequest();
            applyTenant(request, tenantId);
            ResponseEntity<FlowableDataResponse<FlowableProcessInstance>> response = client.queryProcessInstances(
                    request, start, UNPAGED_PAGE_SIZE, null, null);
            FlowableDataResponse<FlowableProcessInstance> body = response != null ? response.getBody() : null;
            if (body == null || body.getData() == null || body.getData().isEmpty()) {
                break;
            }
            for (FlowableProcessInstance instance : body.getData()) {
                if (instance == null || StringUtils.isBlank(instance.getProcessDefinitionId())) {
                    continue;
                }
                counts.merge(instance.getProcessDefinitionId(), 1L, Long::sum);
            }
            if (start + body.getData().size() >= body.getTotal()) {
                break;
            }
            start += body.getData().size();
        }
        return counts;
    }

    protected FlowableDataResponse<FlowableJobResponse> loadDeadletterPage(FlowableManagementApiClient client,
                                                                             @Nullable String tenantId,
                                                                             int start,
                                                                             int size) {
        ResponseEntity<FlowableDataResponse<FlowableJobResponse>> response = client.listDeadletterJobs(
                null, null, null, null, null, null, null, null, null, null,
                tenantId, null, start, size, null, null);
        FlowableDataResponse<FlowableJobResponse> body = response != null ? response.getBody() : null;
        if (body == null) {
            FlowableDataResponse<FlowableJobResponse> empty = new FlowableDataResponse<>();
            empty.setData(List.of());
            empty.setTotal(0L);
            return empty;
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    @Nullable
    protected ProcessDefinitionData resolveProcessDefinition(FlowableProcessApiClient client,
                                                             Map<String, ProcessDefinitionData> cache,
                                                             String processDefinitionId) {
        return cache.computeIfAbsent(processDefinitionId, id -> {
            try {
                ResponseEntity<FlowableProcessDefinition> response = client.getProcessDefinition(id);
                FlowableProcessDefinition body = response != null ? response.getBody() : null;
                if (body == null) {
                    return null;
                }
                ProcessDefinitionData data = processDefinitionMapper.toProcessDefinitionData(body);
                populateDefinitionKey(data);
                return data;
            } catch (FeignException e) {
                log.warn("Unable to load process definition '{}' for dashboard statistics: {}", id, e.getMessage());
                return null;
            }
        });
    }

    protected void populateDefinitionKey(ProcessDefinitionData definition) {
        if (definition == null || StringUtils.isNotBlank(definition.getKey())) {
            return;
        }
        String key = definitionKeyFromId(definition.getProcessDefinitionId());
        if (key != null) {
            definition.setKey(key);
        }
    }

    @Nullable
    protected String definitionKeyFromId(@Nullable String definitionId) {
        if (StringUtils.isBlank(definitionId)) {
            return null;
        }
        String[] parts = definitionId.split(":", -1);
        if (parts.length < 3) {
            return null;
        }
        return parts[0];
    }

    protected List<FlowableHistoricProcessInstance> loadHistoricInstances(FlowableProcessApiClient client,
                                                                            OffsetDateTime from,
                                                                            OffsetDateTime to,
                                                                            boolean startedInPeriod,
                                                                            boolean finishedInPeriod) {
        FlowableHistoricProcessInstanceQueryRequest request = new FlowableHistoricProcessInstanceQueryRequest();
        applyTenant(request, engineTenantProvider.getCurrentUserTenantId());
        String fromText = formatQueryDate(from);
        String toText = formatQueryDate(to);
        if (startedInPeriod) {
            request.setStartedAfter(fromText);
            request.setStartedBefore(toText);
        }
        if (finishedInPeriod) {
            request.setFinished(true);
            request.setFinishedAfter(fromText);
            request.setFinishedBefore(toText);
        }
        try {
            ResponseEntity<FlowableDataResponse<FlowableHistoricProcessInstance>> response =
                    client.queryHistoricProcessInstances(request, 0, uiProperties.getRecentActivityMaxResults(),
                            null, null);
            FlowableDataResponse<FlowableHistoricProcessInstance> body = response != null ? response.getBody() : null;
            return body != null && body.getData() != null ? body.getData() : List.of();
        } catch (FeignException e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic process instances because of connection error: {}", e.getMessage());
            } else {
                log.error("Unable to load historic process instances: {}", e.getMessage());
            }
            return List.of();
        }
    }

    protected List<ProcessExecutionGraphEntry> createDailyStatistics(OffsetDateTime from,
                                                                     OffsetDateTime to,
                                                                     List<FlowableHistoricProcessInstance> started,
                                                                     List<FlowableHistoricProcessInstance> finished) {
        Map<LocalDate, Long> startedByDate = started.stream()
                .map(FlowableHistoricProcessInstance::getStartTime)
                .filter(StringUtils::isNotBlank)
                .map(this::parseHistoricTime)
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(OffsetDateTime::toLocalDate, Collectors.counting()));

        Map<LocalDate, Long> finishedByDate = finished.stream()
                .map(FlowableHistoricProcessInstance::getEndTime)
                .filter(StringUtils::isNotBlank)
                .map(this::parseHistoricTime)
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(OffsetDateTime::toLocalDate, Collectors.counting()));

        LocalDate fromDate = from.toLocalDate();
        LocalDate toDate = to.toLocalDate().plusDays(1);
        Stream<LocalDate> dates = fromDate.datesUntil(toDate);
        return dates.map(date -> {
            ProcessExecutionGraphEntry item = metadata.create(ProcessExecutionGraphEntry.class);
            item.setDate(date);
            item.setStartedInstancesCount(startedByDate.getOrDefault(date, 0L));
            item.setCompletedInstancesCount(finishedByDate.getOrDefault(date, 0L));
            return item;
        }).toList();
    }

    @Nullable
    protected OffsetDateTime parseHistoricTime(String value) {
        try {
            return OffsetDateTime.parse(value, FlowableDateFormats.OFFSET_DATE_TIME);
        } catch (Exception ignored) {
            try {
                return OffsetDateTime.parse(value).withOffsetSameInstant(ZoneOffset.UTC);
            } catch (Exception ex) {
                return null;
            }
        }
    }

    protected String formatQueryDate(OffsetDateTime value) {
        return FlowableDateFormats.formatOffsetDateTime(value.withOffsetSameInstant(ZoneOffset.UTC));
    }

    protected long extractTotal(@Nullable ResponseEntity<? extends FlowableDataResponse<?>> response) {
        if (response == null || !response.getStatusCode().is2xxSuccessful()) {
            return 0;
        }
        FlowableDataResponse<?> body = response.getBody();
        return body != null ? body.getTotal() : 0;
    }

    protected long handleCountFailure(FeignException e, String operation) {
        Throwable rootCause = ExceptionUtils.getRootCause(e);
        if (isConnectionError(rootCause)) {
            log.error("Unable to load {} count because of connection error: {}", operation, e.getMessage());
        } else {
            log.error("Error while {} count loading: {}", operation, e.getMessage());
        }
        return 0;
    }

    protected FlowableProcessApiClient createProcessClient(BpmEngine engine) {
        FeignClientCreationContext<FlowableProcessApiClient> context =
                new FeignClientCreationContext<>(FlowableProcessApiClient.class)
                        .setUrl(engine.getBaseUrl())
                        .setErrorDecoder(errorDecoder)
                        .setRequestInterceptor(engineAuthenticator.createLockAwareAuthInterceptor(engine));
        return feignClientProvider.createClient(context);
    }

    protected FlowableManagementApiClient createManagementClient(BpmEngine engine) {
        FeignClientCreationContext<FlowableManagementApiClient> context =
                new FeignClientCreationContext<>(FlowableManagementApiClient.class)
                        .setUrl(engine.getBaseUrl())
                        .setErrorDecoder(errorDecoder)
                        .setRequestInterceptor(engineAuthenticator.createLockAwareAuthInterceptor(engine));
        return feignClientProvider.createClient(context);
    }

    protected void applyTenant(FlowableProcessInstanceQueryRequest request, @Nullable String tenantId) {
        if (tenantId != null) {
            request.setTenantId(tenantId);
        }
    }

    protected void applyTenant(FlowableHistoricProcessInstanceQueryRequest request, @Nullable String tenantId) {
        if (tenantId != null) {
            request.setTenantId(tenantId);
        }
    }

    protected void applyTenant(FlowableTaskQueryRequest request, @Nullable String tenantId) {
        if (tenantId != null) {
            request.setTenantId(tenantId);
        }
    }
}