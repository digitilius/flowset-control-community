/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.processinstance.impl;

import feign.FeignException;
import feign.utils.ExceptionUtils;
import io.flowset.control.entity.batch.BatchData;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.ProcessInstanceFilter;
import io.flowset.control.entity.processinstance.ProcessInstanceData;
import io.flowset.control.entity.processinstance.ProcessInstanceState;
import io.flowset.control.entity.processinstance.RuntimeProcessInstanceData;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableProcessInstanceMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableFeignErrors;
import io.flowset.control.restsupport.flowable.FlowableHistoricProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricProcessInstanceQueryRequest;
import io.flowset.control.restsupport.flowable.FlowableJobResponse;
import io.flowset.control.restsupport.flowable.FlowableManagementApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessDefinition;
import io.flowset.control.restsupport.flowable.FlowableProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableProcessInstanceActionRequest;
import io.flowset.control.restsupport.flowable.FlowableProcessInstanceCreateRequest;
import io.flowset.control.restsupport.flowable.FlowableProcessInstanceQueryRequest;
import io.flowset.control.restsupport.flowable.FlowableQueries;
import io.flowset.control.restsupport.flowable.FlowableRestVariable;
import io.flowset.control.service.variable.FlowableVariableUtils;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineServiceDelegate;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.processinstance.ProcessInstanceBulkTerminateContext;
import io.flowset.control.service.processinstance.ProcessInstanceLoadContext;
import io.flowset.control.service.processinstance.ProcessInstanceService;
import io.jmix.core.Sort;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import static io.flowset.control.util.ExceptionUtils.isConnectionError;

/**
 * Flowable process-instance adapter. Runtime reads use the runtime query endpoint, historic reads use the historic
 * query/detail endpoints. Flowable has no incidents resource and resolves no tenant for an empty tenant id. Bulk
 * suspend, activate, and terminate have no batch API and run synchronously without returning a batch id.
 */
@EngineServiceDelegate
@Service("control_FlowableProcessInstanceService")
@Slf4j
public class FlowableProcessInstanceServiceImpl implements ProcessInstanceService {

    protected static final int UNPAGED_PAGE_SIZE = 500;
    protected static final int DEADLETTER_LOOKUP_CAP = 1000;
    protected static final int SUSPENDED_LOOKUP_CHUNK_SIZE = 500;
    protected static final String ACTION_ACTIVATE = "activate";
    protected static final String ACTION_SUSPEND = "suspend";
    protected static final Map<String, String> RUNTIME_SORT_PROPERTIES = Map.of(
            "id", "id",
            "instanceId", "id",
            "processDefinitionId", "processDefinitionId",
            "processDefinitionKey", "processDefinitionKey",
            "businessKey", "businessKey",
            "startTime", "startTime",
            "tenantId", "tenantId");
    protected static final Map<String, String> HISTORY_SORT_PROPERTIES = Map.of(
            "id", "processInstanceId",
            "instanceId", "processInstanceId",
            "processDefinitionId", "processDefinitionId",
            "businessKey", "businessKey",
            "startTime", "startTime",
            "endTime", "endTime",
            "duration", "duration",
            "tenantId", "tenantId");

    protected final EngineService engineService;
    protected final FeignClientProvider feignClientProvider;
    protected final EngineAuthenticator engineAuthenticator;
    protected final FlowableFeignErrorDecoder errorDecoder;
    protected final EngineTenantProvider engineTenantProvider;
    protected final FlowableProcessInstanceMapper processInstanceMapper;

    public FlowableProcessInstanceServiceImpl(EngineService engineService,
                                               FeignClientProvider feignClientProvider,
                                               EngineAuthenticator engineAuthenticator,
                                               FlowableFeignErrorDecoder errorDecoder,
                                               EngineTenantProvider engineTenantProvider,
                                               FlowableProcessInstanceMapper processInstanceMapper) {
        this.engineService = engineService;
        this.feignClientProvider = feignClientProvider;
        this.engineAuthenticator = engineAuthenticator;
        this.errorDecoder = errorDecoder;
        this.engineTenantProvider = engineTenantProvider;
        this.processInstanceMapper = processInstanceMapper;
    }

    @Override
    public List<ProcessInstanceData> findAllHistoricInstances(ProcessInstanceLoadContext loadContext) {
        try {
            ProcessInstanceFilter filter = loadContext.getFilter();
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            boolean markIncidents = loadContext.isLoadIncidents() || isWithIncidentsFilter(filter);
            Set<String> incidentInstanceIds = markIncidents
                    ? loadDistinctDeadletterProcessInstanceIds(tenantId) : Set.of();
            if (isWithIncidentsFilter(filter) && incidentInstanceIds.isEmpty()) {
                return List.of();
            }

            FlowableHistoricProcessInstanceQueryRequest request = buildHistoricQueryRequest(filter, tenantId);
            applyWithIncidentsHistoricQuery(request, filter, incidentInstanceIds);
            FlowableProcessApiClient client = createClient();

            List<FlowableHistoricProcessInstance> rows;
            if (isSuspendedStateFilter(filter)) {
                rows = loadAllHistoricPages(client, request, null);
                // One chunked runtime lookup per call over all running rows; reused for both filtering and mapping.
                Set<String> suspendedIds = loadRunningSuspendedIds(client, rows, tenantId);
                rows = filterEmulatedState(rows, filter, suspendedIds);
                rows = applyHistoricSorting(rows, loadContext.getSort());
                rows = applyHistoricPaging(rows, loadContext.getFirstResult(), loadContext.getMaxResults());
                return mapHistoricRows(rows, suspendedIds, markIncidents ? incidentInstanceIds : null);
            }

            if (isDefinitionKeySort(loadContext.getSort())) {
                rows = loadAllHistoricPages(client, request, null);
                // One chunked runtime lookup per call over all running rows; reused for both filtering and mapping.
                Set<String> suspendedIds = loadRunningSuspendedIds(client, rows, tenantId);
                rows = applyHistoricSorting(rows, loadContext.getSort());
                rows = applyHistoricPaging(rows, loadContext.getFirstResult(), loadContext.getMaxResults());
                return mapHistoricRows(rows, suspendedIds, markIncidents ? incidentInstanceIds : null);
            }

            if (loadContext.getFirstResult() != null && loadContext.getMaxResults() != null) {
                FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                        loadContext.getFirstResult(), loadContext.getMaxResults(), loadContext.getSort(),
                        HISTORY_SORT_PROPERTIES);
                FlowableDataResponse<FlowableHistoricProcessInstance> response = loadHistoricPage(client, request, page);
                rows = response.getData();
            } else {
                rows = loadAllHistoricPages(client, request, loadContext.getSort());
            }
            // One chunked runtime lookup per call over running rows, reused to populate suspended flags.
            Set<String> suspendedIds = loadRunningSuspendedIds(client, rows, tenantId);
            return mapHistoricRows(rows, suspendedIds, markIncidents ? incidentInstanceIds : null);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load historic process instances because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic process instances because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public List<RuntimeProcessInstanceData> findAllRuntimeInstances(ProcessInstanceLoadContext loadContext) {
        try {
            ProcessInstanceFilter filter = loadContext.getFilter();
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            boolean markIncidents = loadContext.isLoadIncidents() || isWithIncidentsFilter(filter);
            Set<String> incidentInstanceIds = markIncidents
                    ? loadDistinctDeadletterProcessInstanceIds(tenantId) : Set.of();
            if (isWithIncidentsFilter(filter) && incidentInstanceIds.isEmpty()) {
                return List.of();
            }

            FlowableProcessInstanceQueryRequest request = buildRuntimeQueryRequest(filter, tenantId);
            applyWithIncidentsRuntimeQuery(request, filter, incidentInstanceIds);
            FlowableProcessApiClient client = createClient();

            List<FlowableProcessInstance> instances;
            if (loadContext.getFirstResult() != null && loadContext.getMaxResults() != null) {
                FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                        loadContext.getFirstResult(), loadContext.getMaxResults(), loadContext.getSort(),
                        RUNTIME_SORT_PROPERTIES);
                FlowableDataResponse<FlowableProcessInstance> response = loadRuntimePage(client, request, page);
                instances = response.getData();
            } else {
                instances = loadAllRuntimePages(client, request, loadContext.getSort());
            }
            return mapRuntimeInstances(instances, markIncidents ? incidentInstanceIds : null);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load runtime process instances because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load runtime process instances because of connection error: {}", e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public long getHistoricInstancesCount(ProcessInstanceFilter filter) {
        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            Set<String> incidentInstanceIds = isWithIncidentsFilter(filter)
                    ? loadDistinctDeadletterProcessInstanceIds(tenantId) : Set.of();
            if (isWithIncidentsFilter(filter) && incidentInstanceIds.isEmpty()) {
                return 0;
            }

            FlowableHistoricProcessInstanceQueryRequest request = buildHistoricQueryRequest(filter, tenantId);
            applyWithIncidentsHistoricQuery(request, filter, incidentInstanceIds);
            FlowableProcessApiClient client = createClient();

            if (isSuspendedStateFilter(filter)) {
                List<FlowableHistoricProcessInstance> rows = loadAllHistoricPages(client, request, null);
                // One chunked runtime lookup per call over all running rows; reused for state filtering.
                Set<String> suspendedIds = loadRunningSuspendedIds(client, rows, tenantId);
                return filterEmulatedState(rows, filter, suspendedIds).size();
            }

            FlowableDataResponse<FlowableHistoricProcessInstance> response = loadHistoricPage(
                    client, request, FlowableQueries.list(0, 1));
            return response.getTotal();
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load historic process instances count because BPM engine not selected");
                return 0;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic process instances count because of connection error: {}",
                        e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public long getRuntimeInstancesCount(ProcessInstanceFilter filter) {
        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            Set<String> incidentInstanceIds = isWithIncidentsFilter(filter)
                    ? loadDistinctDeadletterProcessInstanceIds(tenantId) : Set.of();
            if (isWithIncidentsFilter(filter) && incidentInstanceIds.isEmpty()) {
                return 0;
            }

            FlowableProcessInstanceQueryRequest request = buildRuntimeQueryRequest(filter, tenantId);
            applyWithIncidentsRuntimeQuery(request, filter, incidentInstanceIds);
            FlowableProcessApiClient client = createClient();
            FlowableDataResponse<FlowableProcessInstance> response = loadRuntimePage(
                    client, request, FlowableQueries.list(0, 1));
            return response.getTotal();
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load runtime process instances count because BPM engine not selected");
                return 0;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load runtime process instances count because of connection error: {}",
                        e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public ProcessInstanceData getProcessInstanceById(String processInstanceId) {
        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();
            ResponseEntity<FlowableHistoricProcessInstance> response =
                    client.getHistoricProcessInstance(processInstanceId);
            if (response == null || response.getStatusCode() == null
                    || !response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                log.warn("Unable to load historic process instance by id '{}' because it was not returned",
                        processInstanceId);
                return null;
            }

            FlowableHistoricProcessInstance row = response.getBody();
            if (tenantId != null && !tenantsEqual(tenantId, row.getTenantId())) {
                log.warn("Historic process instance by id '{}' belongs to another tenant", processInstanceId);
                return null;
            }

            boolean suspended = false;
            if (isRunning(row)) {
                String instanceId = row.getId() != null ? row.getId() : processInstanceId;
                FlowableProcessInstanceQueryRequest suspendedRequest = new FlowableProcessInstanceQueryRequest();
                suspendedRequest.setProcessInstanceId(instanceId);
                suspendedRequest.setSuspended(true);
                applyTenant(suspendedRequest, tenantId);
                FlowableDataResponse<FlowableProcessInstance> suspendedResponse = loadRuntimePage(
                        client, suspendedRequest, FlowableQueries.list(0, 1));
                suspended = suspendedResponse.getData().stream()
                        .filter(Objects::nonNull)
                        .anyMatch(instance -> Objects.equals(instance.getId(), instanceId));
            }

            ProcessInstanceData data = processInstanceMapper.toProcessInstanceData(row, suspended);
            fillDefinitionKeyAndVersion(client, data);
            return data;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load process instance by id '{}' because BPM engine not selected",
                        processInstanceId);
                return null;
            }
            if (isNotFound(e)) {
                log.warn("Process instance by id '{}' not found: {}", processInstanceId, e.getMessage());
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load process instance by id '{}' because of connection error: {}",
                        processInstanceId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public ProcessInstanceData startProcessByDefinitionId(String processDefinitionId,
                                                          Collection<VariableInstanceData> variableInstances,
                                                          @Nullable String businessKey) {
        try {
            FlowableProcessInstanceCreateRequest request = new FlowableProcessInstanceCreateRequest();
            request.setProcessDefinitionId(processDefinitionId);
            if (StringUtils.isNotBlank(businessKey)) {
                request.setBusinessKey(businessKey);
            }
            List<FlowableRestVariable> variables = FlowableVariableUtils.createRestVariables(variableInstances);
            if (!variables.isEmpty()) {
                request.setVariables(variables);
            }

            FlowableProcessApiClient client = createClient();
            ResponseEntity<FlowableProcessInstance> response = client.createProcessInstance(request);
            FlowableProcessInstance body = response != null ? response.getBody() : null;
            if (response == null || response.getStatusCode() == null || !response.getStatusCode().is2xxSuccessful()
                    || body == null) {
                throw new IllegalStateException("Unable to start process by definition id '" + processDefinitionId
                        + "' because the engine returned no process instance");
            }
            return processInstanceMapper.toProcessInstanceData(body);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to start process by definition id '{}' because BPM engine not selected",
                        processDefinitionId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to start process by definition id '{}' because of connection error: {}",
                        processDefinitionId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public void suspendById(String processInstanceId) {
        try {
            changeProcessInstanceStateById(createClient(), processInstanceId, ACTION_SUSPEND);
        } catch (Exception e) {
            handleWriteException(e, "suspend", processInstanceId);
        }
    }

    @Override
    public void activateById(String processInstanceId) {
        try {
            changeProcessInstanceStateById(createClient(), processInstanceId, ACTION_ACTIVATE);
        } catch (Exception e) {
            handleWriteException(e, "activate", processInstanceId);
        }
    }

    @Override
    public void terminateById(String processInstanceId) {
        try {
            createClient().deleteProcessInstance(processInstanceId, null);
        } catch (Exception e) {
            handleWriteException(e, "terminate", processInstanceId);
        }
    }

    @Nullable
    @Override
    public BatchData terminateByIdsAsync(ProcessInstanceBulkTerminateContext context) {
        try {
            warnUnsupportedTerminateSkipFlags(context);
            FlowableProcessApiClient client = createClient();
            List<String> ids = context != null ? context.getProcessInstanceIds() : null;
            if (CollectionUtils.isEmpty(ids)) {
                return null;
            }
            String deleteReason = context != null ? textFilter(context.getReason()) : null;
            for (String processInstanceId : ids) {
                if (StringUtils.isBlank(processInstanceId)) {
                    continue;
                }
                try {
                    client.deleteProcessInstance(processInstanceId, deleteReason);
                } catch (RuntimeException e) {
                    if (isNotFound(e)) {
                        log.debug("Process instance '{}' was not found while bulk terminating; skipping",
                                processInstanceId);
                        continue;
                    }
                    throw e;
                }
            }
            return null;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to terminate process instances by ids because BPM engine not selected");
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to terminate process instances because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public BatchData activateByIdsAsync(List<String> processInstancesIds) {
        return changeProcessInstanceStateByIds(processInstancesIds, ACTION_ACTIVATE);
    }

    @Nullable
    @Override
    public BatchData suspendByIdsAsync(List<String> processInstancesIds) {
        return changeProcessInstanceStateByIds(processInstancesIds, ACTION_SUSPEND);
    }

    @Nullable
    protected BatchData changeProcessInstanceStateByIds(@Nullable List<String> processInstanceIds, String action) {
        try {
            if (CollectionUtils.isEmpty(processInstanceIds)) {
                return null;
            }
            FlowableProcessApiClient client = createClient();
            for (String processInstanceId : processInstanceIds) {
                if (StringUtils.isBlank(processInstanceId)) {
                    continue;
                }
                changeProcessInstanceStateById(client, processInstanceId, action);
            }
            return null;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to change process instance state by ids because BPM engine not selected");
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to change process instance state by ids because of connection error: {}",
                        e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    protected void changeProcessInstanceStateById(FlowableProcessApiClient client,
                                                  String processInstanceId,
                                                  String action) {
        FlowableProcessInstanceActionRequest request = new FlowableProcessInstanceActionRequest();
        request.setAction(action);
        try {
            client.updateProcessInstance(processInstanceId, request);
        } catch (RuntimeException e) {
            if (isTargetStateConflict(e, action)) {
                log.debug("Process instance '{}' is already in target state for action '{}'", processInstanceId,
                        action);
                return;
            }
            throw e;
        }
    }

    protected void warnUnsupportedTerminateSkipFlags(@Nullable ProcessInstanceBulkTerminateContext context) {
        if (context == null) {
            return;
        }
        if (Boolean.TRUE.equals(context.getSkipCustomListeners())) {
            log.warn("Flowable does not support skipCustomListeners for process instance delete; ignoring");
        }
        if (Boolean.TRUE.equals(context.getSkipSubprocesses())) {
            log.warn("Flowable does not support skipSubprocesses for process instance delete; ignoring");
        }
        if (Boolean.TRUE.equals(context.getSkipIoMappings())) {
            log.warn("Flowable does not support skipIoMappings for process instance delete; ignoring");
        }
    }

    protected void handleWriteException(Exception e, String operation, String processInstanceId) {
        Throwable rootCause = ExceptionUtils.getRootCause(e);
        if (rootCause instanceof EngineNotSelectedException) {
            log.warn("Unable to {} process instance by id '{}' because BPM engine not selected", operation,
                    processInstanceId);
            return;
        }
        if (isConnectionError(rootCause)) {
            log.error("Unable to {} process instance by id '{}' because of connection error: {}", operation,
                    processInstanceId, e.getMessage());
            throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
        }
        if (e instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        throw new RuntimeException(e);
    }

    protected boolean isTargetStateConflict(Throwable error, String action) {
        String expectedText = targetStateConflictText(action);
        if (expectedText == null) {
            return false;
        }
        Throwable current = error;
        while (current != null) {
            if (current instanceof RemoteProcessEngineException remoteException
                    && StringUtils.equalsIgnoreCase(remoteException.getEngineExceptionType(), "Conflict")
                    && StringUtils.containsIgnoreCase(remoteException.getResponseMessage(), expectedText)) {
                return true;
            }
            if (current instanceof FeignException feignException && feignException.status() == 409) {
                String body = feignException.contentUTF8();
                if (StringUtils.containsIgnoreCase(body, expectedText)) {
                    return true;
                }
            }
            Throwable cause = current.getCause();
            if (cause == current) {
                break;
            }
            current = cause;
        }
        return false;
    }

    @Nullable
    protected String targetStateConflictText(String action) {
        if (ACTION_ACTIVATE.equals(action)) {
            return "is already active";
        }
        if (ACTION_SUSPEND.equals(action)) {
            return "is already suspended";
        }
        return null;
    }

    @Override
    public long getCountByProcessDefinitionId(String processDefinitionId) {
        try {
            FlowableProcessInstanceQueryRequest request = new FlowableProcessInstanceQueryRequest();
            request.setProcessDefinitionId(processDefinitionId);
            FlowableProcessApiClient client = createClient();
            applyTenant(request, engineTenantProvider.getCurrentUserTenantId());
            return loadTotalOrMinusOne(client, request);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to get process instance count by process definition id '{}' because BPM engine not selected",
                        processDefinitionId);
                return -1;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to get process instance count by process definition id '{}' because of connection error: {}",
                        processDefinitionId, e.getMessage());
                return -1;
            }
            throw e;
        }
    }

    @Override
    public long getCountByDeploymentId(String deploymentId) {
        try {
            FlowableProcessInstanceQueryRequest request = new FlowableProcessInstanceQueryRequest();
            request.setDeploymentId(deploymentId);
            FlowableProcessApiClient client = createClient();
            applyTenant(request, engineTenantProvider.getCurrentUserTenantId());
            return loadTotalOrMinusOne(client, request);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to get process instance count by deployment id '{}' because BPM engine not selected",
                        deploymentId);
                return -1;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to get process instance count by deployment id '{}' because of connection error: {}",
                        deploymentId, e.getMessage());
                return -1;
            }
            throw e;
        }
    }

    @Override
    public long getCountByProcessDefinitionKey(String processDefinitionKey) {
        try {
            FlowableProcessInstanceQueryRequest request = new FlowableProcessInstanceQueryRequest();
            request.setProcessDefinitionKey(processDefinitionKey);
            FlowableProcessApiClient client = createClient();
            applyTenant(request, engineTenantProvider.getCurrentUserTenantId());
            return loadTotalOrMinusOne(client, request);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to get process instance count by process definition key '{}' because BPM engine not selected",
                        processDefinitionKey);
                return -1;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to get process instance count by process definition key '{}' because of connection error: {}",
                        processDefinitionKey, e.getMessage());
                return -1;
            }
            throw e;
        }
    }

    protected FlowableProcessApiClient createClient() {
        BpmEngine engine = requireSelectedEngine();
        FeignClientCreationContext<FlowableProcessApiClient> context =
                new FeignClientCreationContext<>(FlowableProcessApiClient.class)
                        .setUrl(engine.getBaseUrl())
                        .setErrorDecoder(errorDecoder)
                        .setRequestInterceptor(engineAuthenticator.createLockAwareAuthInterceptor(engine));
        return feignClientProvider.createClient(context);
    }

    protected FlowableManagementApiClient createManagementClient() {
        BpmEngine engine = requireSelectedEngine();
        FeignClientCreationContext<FlowableManagementApiClient> context =
                new FeignClientCreationContext<>(FlowableManagementApiClient.class)
                        .setUrl(engine.getBaseUrl())
                        .setErrorDecoder(errorDecoder)
                        .setRequestInterceptor(engineAuthenticator.createLockAwareAuthInterceptor(engine));
        return feignClientProvider.createClient(context);
    }

    protected BpmEngine requireSelectedEngine() {
        BpmEngine engine = engineService.getSelectedEngine();
        if (engine == null) {
            throw new EngineNotSelectedException("BPM engine not selected");
        }
        return engine;
    }

    protected Set<String> loadDistinctDeadletterProcessInstanceIds(@Nullable String tenantId) {
        FlowableManagementApiClient client = createManagementClient();
        Set<String> processInstanceIds = new LinkedHashSet<>();
        int start = 0;
        int loaded = 0;
        while (loaded < DEADLETTER_LOOKUP_CAP) {
            int pageSize = Math.min(UNPAGED_PAGE_SIZE, DEADLETTER_LOOKUP_CAP - loaded);
            ResponseEntity<FlowableDataResponse<FlowableJobResponse>> response = client.listDeadletterJobs(
                    null, null, null, null, null, null, null, null, null, null,
                    tenantId, null, start, pageSize, null, null);
            FlowableDataResponse<FlowableJobResponse> body = response != null ? response.getBody() : null;
            if (body == null || body.getData() == null || body.getData().isEmpty()) {
                break;
            }
            for (FlowableJobResponse job : body.getData()) {
                if (job != null && StringUtils.isNotBlank(job.getProcessInstanceId())) {
                    processInstanceIds.add(job.getProcessInstanceId());
                }
            }
            loaded += body.getData().size();
            if (loaded >= body.getTotal() || body.getData().size() < pageSize) {
                break;
            }
            start += body.getData().size();
        }
        return processInstanceIds;
    }

    protected void applyWithIncidentsHistoricQuery(FlowableHistoricProcessInstanceQueryRequest request,
                                                   @Nullable ProcessInstanceFilter filter,
                                                   Set<String> incidentInstanceIds) {
        if (filter == null || !Boolean.TRUE.equals(filter.getWithIncidents())) {
            return;
        }
        List<String> narrowed = narrowToIncidentProcessInstanceIds(filter, incidentInstanceIds);
        request.setProcessInstanceId(null);
        request.setProcessInstanceIds(narrowed);
    }

    protected void applyWithIncidentsRuntimeQuery(FlowableProcessInstanceQueryRequest request,
                                                  @Nullable ProcessInstanceFilter filter,
                                                  Set<String> incidentInstanceIds) {
        if (filter == null || !Boolean.TRUE.equals(filter.getWithIncidents())) {
            return;
        }
        Set<String> narrowed = new LinkedHashSet<>(narrowToIncidentProcessInstanceIds(filter, incidentInstanceIds));
        request.setProcessInstanceId(null);
        request.setProcessInstanceIds(narrowed);
    }

    protected List<String> narrowToIncidentProcessInstanceIds(@Nullable ProcessInstanceFilter filter,
                                                              Set<String> incidentInstanceIds) {
        if (CollectionUtils.isEmpty(incidentInstanceIds)) {
            return List.of();
        }
        if (filter == null) {
            return new ArrayList<>(incidentInstanceIds);
        }
        String singleId = textFilter(filter.getProcessInstanceId());
        if (singleId != null) {
            return incidentInstanceIds.contains(singleId) ? List.of(singleId) : List.of();
        }
        List<String> explicitIds = toDistinctList(filter.getProcessInstanceIds());
        if (CollectionUtils.isNotEmpty(explicitIds)) {
            return explicitIds.stream()
                    .filter(incidentInstanceIds::contains)
                    .toList();
        }
        return new ArrayList<>(incidentInstanceIds);
    }

    protected FlowableProcessInstanceQueryRequest buildRuntimeQueryRequest(@Nullable ProcessInstanceFilter filter,
                                                                          @Nullable String tenantId) {
        FlowableProcessInstanceQueryRequest request = new FlowableProcessInstanceQueryRequest();
        if (filter != null) {
            request.setProcessInstanceId(textFilter(filter.getProcessInstanceId()));
            Set<String> processInstanceIds = toLinkedSet(filter.getProcessInstanceIds());
            if (CollectionUtils.isNotEmpty(processInstanceIds)) {
                request.setProcessInstanceIds(processInstanceIds);
            }
            request.setProcessDefinitionId(textFilter(filter.getProcessDefinitionId()));
            request.setProcessDefinitionKey(textFilter(filter.getProcessDefinitionKey()));
            request.setProcessBusinessKeyLike(likeFilter(filter.getBusinessKeyLike()));
            if (filter.getSuspended() != null) {
                request.setSuspended(Boolean.TRUE);
            } else if (filter.getActive() != null) {
                request.setSuspended(Boolean.FALSE);
            }
            Set<String> activeActivityIds = toLinkedSet(filter.getActiveActivityIdIn());
            if (CollectionUtils.isNotEmpty(activeActivityIds)) {
                request.setActiveActivityIds(activeActivityIds);
            }
        }
        applyTenant(request, tenantId);
        return request;
    }

    protected FlowableHistoricProcessInstanceQueryRequest buildHistoricQueryRequest(
            @Nullable ProcessInstanceFilter filter, @Nullable String tenantId) {
        FlowableHistoricProcessInstanceQueryRequest request = new FlowableHistoricProcessInstanceQueryRequest();
        if (filter != null) {
            request.setProcessInstanceId(textFilter(filter.getProcessInstanceId()));
            List<String> processInstanceIds = toDistinctList(filter.getProcessInstanceIds());
            if (CollectionUtils.isNotEmpty(processInstanceIds)) {
                request.setProcessInstanceIds(processInstanceIds);
            }
            request.setProcessDefinitionId(textFilter(filter.getProcessDefinitionId()));
            request.setProcessDefinitionKey(textFilter(filter.getProcessDefinitionKey()));
            request.setProcessBusinessKeyLike(likeFilter(filter.getBusinessKeyLike()));

            if (filter.getState() == ProcessInstanceState.COMPLETED) {
                request.setFinished(Boolean.TRUE);
            } else if (isSuspendedStateFilter(filter)
                    || Boolean.TRUE.equals(filter.getUnfinished())) {
                request.setFinished(Boolean.FALSE);
            }

            Set<String> activeActivityIds = toLinkedSet(filter.getActiveActivityIdIn());
            if (CollectionUtils.isNotEmpty(activeActivityIds)) {
                request.setActiveActivityIds(activeActivityIds);
            }
            request.setStartedAfter(toIsoDate(filter.getStartTimeAfter()));
            request.setStartedBefore(toIsoDate(filter.getStartTimeBefore()));
            request.setFinishedAfter(toIsoDate(filter.getEndTimeAfter()));
            request.setFinishedBefore(toIsoDate(filter.getEndTimeBefore()));
        }
        applyHistoricTenant(request, tenantId);
        return request;
    }

    protected boolean isWithIncidentsFilter(@Nullable ProcessInstanceFilter filter) {
        return filter != null && Boolean.TRUE.equals(filter.getWithIncidents());
    }

    protected boolean isSuspendedStateFilter(@Nullable ProcessInstanceFilter filter) {
        if (filter == null) {
            return false;
        }
        ProcessInstanceState state = filter.getState();
        return state == ProcessInstanceState.ACTIVE || state == ProcessInstanceState.SUSPENDED;
    }

    protected boolean isRunning(@Nullable FlowableHistoricProcessInstance row) {
        if (row == null) {
            return false;
        }
        if (StringUtils.equalsIgnoreCase("running", row.getState())) {
            return true;
        }
        if (StringUtils.isBlank(row.getState())) {
            return StringUtils.isBlank(row.getEndTime());
        }
        return false;
    }

    protected boolean isDefinitionKeySort(@Nullable Sort sort) {
        if (sort == null) {
            return false;
        }
        for (Sort.Order order : sort.getOrders()) {
            String property = order.getProperty();
            if ("processDefinitionKey".equals(property)) {
                return true;
            }
            if (HISTORY_SORT_PROPERTIES.containsKey(property)) {
                return false;
            }
        }
        return false;
    }

    protected FlowableDataResponse<FlowableProcessInstance> loadRuntimePage(
            FlowableProcessApiClient client,
            FlowableProcessInstanceQueryRequest request,
            FlowableQueries.FlowableListQuery page) {
        ResponseEntity<FlowableDataResponse<FlowableProcessInstance>> response = client.queryProcessInstances(
                request, page.start(), page.size(), page.sort(), page.order());
        FlowableDataResponse<FlowableProcessInstance> body = response != null ? response.getBody() : null;
        if (body == null) {
            body = new FlowableDataResponse<>();
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    protected FlowableDataResponse<FlowableHistoricProcessInstance> loadHistoricPage(
            FlowableProcessApiClient client,
            FlowableHistoricProcessInstanceQueryRequest request,
            FlowableQueries.FlowableListQuery page) {
        ResponseEntity<FlowableDataResponse<FlowableHistoricProcessInstance>> response =
                client.queryHistoricProcessInstances(request, page.start(), page.size(), page.sort(), page.order());
        FlowableDataResponse<FlowableHistoricProcessInstance> body = response != null ? response.getBody() : null;
        if (body == null) {
            body = new FlowableDataResponse<>();
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    protected List<FlowableProcessInstance> loadAllRuntimePages(FlowableProcessApiClient client,
                                                                FlowableProcessInstanceQueryRequest request,
                                                                @Nullable Sort sort) {
        List<FlowableProcessInstance> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                    start, UNPAGED_PAGE_SIZE, sort, RUNTIME_SORT_PROPERTIES);
            FlowableDataResponse<FlowableProcessInstance> response = loadRuntimePage(client, request, page);
            List<FlowableProcessInstance> data = response.getData();
            result.addAll(data);

            if (data.isEmpty() || result.size() >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected List<FlowableHistoricProcessInstance> loadAllHistoricPages(
            FlowableProcessApiClient client,
            FlowableHistoricProcessInstanceQueryRequest request,
            @Nullable Sort sort) {
        List<FlowableHistoricProcessInstance> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                    start, UNPAGED_PAGE_SIZE, sort, HISTORY_SORT_PROPERTIES);
            FlowableDataResponse<FlowableHistoricProcessInstance> response = loadHistoricPage(client, request, page);
            List<FlowableHistoricProcessInstance> data = response.getData();
            result.addAll(data);

            if (data.isEmpty() || result.size() >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    /**
     * Resolves runtime suspended ids for the given instance ids in chunks of at most
     * {@link #SUSPENDED_LOOKUP_CHUNK_SIZE}. Callers invoke this once per service call and reuse the result both for
     * state emulation and for populating suspended flags.
     */
    protected Set<String> loadSuspendedInstanceIds(FlowableProcessApiClient client,
                                                   Collection<String> ids,
                                                   @Nullable String tenantId) {
        if (CollectionUtils.isEmpty(ids)) {
            return Set.of();
        }
        List<String> uniqueIds = ids.stream()
                .filter(StringUtils::isNotBlank)
                .distinct()
                .toList();
        if (uniqueIds.isEmpty()) {
            return Set.of();
        }

        Set<String> result = new LinkedHashSet<>();
        for (int fromIndex = 0; fromIndex < uniqueIds.size(); fromIndex += SUSPENDED_LOOKUP_CHUNK_SIZE) {
            int toIndex = Math.min(fromIndex + SUSPENDED_LOOKUP_CHUNK_SIZE, uniqueIds.size());
            List<String> chunk = uniqueIds.subList(fromIndex, toIndex);

            FlowableProcessInstanceQueryRequest request = new FlowableProcessInstanceQueryRequest();
            request.setProcessInstanceIds(new LinkedHashSet<>(chunk));
            request.setSuspended(true);
            applyTenant(request, tenantId);

            FlowableDataResponse<FlowableProcessInstance> response = loadRuntimePage(
                    client, request, FlowableQueries.list(0, chunk.size()));
            for (FlowableProcessInstance instance : response.getData()) {
                if (instance != null && instance.getId() != null) {
                    result.add(instance.getId());
                }
            }
        }
        return result;
    }

    protected Set<String> loadRunningSuspendedIds(FlowableProcessApiClient client,
                                                  @Nullable Collection<FlowableHistoricProcessInstance> rows,
                                                  @Nullable String tenantId) {
        if (CollectionUtils.isEmpty(rows)) {
            return Set.of();
        }
        List<String> runningIds = rows.stream()
                .filter(Objects::nonNull)
                .filter(this::isRunning)
                .map(FlowableHistoricProcessInstance::getId)
                .filter(StringUtils::isNotBlank)
                .toList();
        return loadSuspendedInstanceIds(client, runningIds, tenantId);
    }

    protected List<FlowableHistoricProcessInstance> filterEmulatedState(
            List<FlowableHistoricProcessInstance> rows,
            @Nullable ProcessInstanceFilter filter,
            Set<String> suspendedIds) {
        if (rows == null || rows.isEmpty() || filter == null) {
            return rows == null ? List.of() : rows;
        }
        ProcessInstanceState state = filter.getState();
        if (state == ProcessInstanceState.SUSPENDED) {
            return rows.stream()
                    .filter(row -> isSuspendedRow(row, suspendedIds))
                    .toList();
        }
        if (state == ProcessInstanceState.ACTIVE) {
            return rows.stream()
                    .filter(row -> isRunning(row) && !isSuspendedRow(row, suspendedIds))
                    .toList();
        }
        return rows;
    }

    protected boolean isSuspendedRow(@Nullable FlowableHistoricProcessInstance row, Set<String> suspendedIds) {
        return row != null && row.getId() != null && isRunning(row) && suspendedIds.contains(row.getId());
    }

    protected List<ProcessInstanceData> mapHistoricRows(
            @Nullable List<FlowableHistoricProcessInstance> rows,
            Set<String> suspendedIds,
            @Nullable Set<String> incidentInstanceIds) {
        if (rows == null) {
            return List.of();
        }
        return rows.stream()
                .filter(Objects::nonNull)
                .map(row -> {
                    boolean suspended = isSuspendedRow(row, suspendedIds);
                    ProcessInstanceData data = processInstanceMapper.toProcessInstanceData(row, suspended);
                    if (data != null && incidentInstanceIds != null && row.getId() != null) {
                        data.setHasIncidents(incidentInstanceIds.contains(row.getId()));
                    }
                    return data;
                })
                .filter(Objects::nonNull)
                .toList();
    }

    protected List<FlowableHistoricProcessInstance> applyHistoricSorting(
            List<FlowableHistoricProcessInstance> rows,
            @Nullable Sort sort) {
        if (rows == null || rows.isEmpty()) {
            return rows == null ? List.of() : rows;
        }

        Sort.Order definitionKeyOrder = firstRecognizedDefinitionKeyOrder(sort);
        if (definitionKeyOrder != null) {
            boolean descending = definitionKeyOrder.getDirection() == Sort.Direction.DESC;
            // Null keys sort last in both directions; id ascending is the tie-breaker regardless of direction.
            Comparator<FlowableHistoricProcessInstance> keyComparator = Comparator.comparing(
                    row -> definitionKeyFromId(row.getProcessDefinitionId()),
                    Comparator.nullsLast(descending
                            ? Comparator.<String>reverseOrder()
                            : Comparator.<String>naturalOrder()));
            Comparator<FlowableHistoricProcessInstance> comparator = keyComparator
                    .thenComparing(row -> row.getId(), Comparator.nullsLast(Comparator.naturalOrder()));
            return rows.stream()
                    .filter(Objects::nonNull)
                    .sorted(comparator)
                    .toList();
        }

        FlowableQueries.FlowableListQuery query = FlowableQueries.list(0, 1, sort, HISTORY_SORT_PROPERTIES);
        Comparator<FlowableHistoricProcessInstance> primary = historicComparator(query.sort());
        if (FlowableQueries.ORDER_DESC.equals(query.order())) {
            primary = primary.reversed();
        }
        Comparator<FlowableHistoricProcessInstance> comparator = primary
                .thenComparing(row -> row.getId(), Comparator.nullsLast(Comparator.naturalOrder()));
        return rows.stream()
                .filter(Objects::nonNull)
                .sorted(comparator)
                .toList();
    }

    protected Sort.Order firstRecognizedDefinitionKeyOrder(@Nullable Sort sort) {
        if (sort == null) {
            return null;
        }
        for (Sort.Order order : sort.getOrders()) {
            String property = order.getProperty();
            if ("processDefinitionKey".equals(property)) {
                return order;
            }
            if (HISTORY_SORT_PROPERTIES.containsKey(property)) {
                return null;
            }
        }
        return null;
    }

    protected Comparator<FlowableHistoricProcessInstance> historicComparator(@Nullable String sortField) {
        return switch (sortField != null ? sortField : "processInstanceId") {
            case "processDefinitionId" -> historicComparator(FlowableHistoricProcessInstance::getProcessDefinitionId);
            case "businessKey" -> historicComparator(FlowableHistoricProcessInstance::getBusinessKey);
            case "startTime" -> historicComparator(row -> parseDateTime(row.getStartTime()));
            case "endTime" -> historicComparator(row -> parseDateTime(row.getEndTime()));
            case "duration" -> historicComparator(FlowableHistoricProcessInstance::getDurationInMillis);
            case "tenantId" -> historicComparator(FlowableHistoricProcessInstance::getTenantId);
            default -> historicComparator(FlowableHistoricProcessInstance::getId);
        };
    }

    protected <T extends Comparable<? super T>> Comparator<FlowableHistoricProcessInstance> historicComparator(
            Function<FlowableHistoricProcessInstance, T> extractor) {
        return Comparator.comparing(extractor, Comparator.nullsLast(Comparator.naturalOrder()));
    }

    protected List<FlowableHistoricProcessInstance> applyHistoricPaging(
            List<FlowableHistoricProcessInstance> rows,
            @Nullable Integer firstResult,
            @Nullable Integer maxResults) {
        if (firstResult == null || maxResults == null) {
            return rows;
        }
        FlowableQueries.list(firstResult, maxResults);

        int fromIndex = Math.min(firstResult, rows.size());
        long requestedEnd = (long) firstResult + maxResults;
        int toIndex = (int) Math.min(requestedEnd, rows.size());
        return rows.subList(fromIndex, toIndex);
    }

    protected void fillDefinitionKeyAndVersion(FlowableProcessApiClient client,
                                               @Nullable ProcessInstanceData data) {
        if (data == null) {
            return;
        }
        String definitionId = data.getProcessDefinitionId();
        if (StringUtils.isBlank(definitionId) || definitionKeyFromId(definitionId) != null) {
            return;
        }
        if (data.getProcessDefinitionKey() != null && data.getProcessDefinitionVersion() != null) {
            return;
        }
        try {
            ResponseEntity<FlowableProcessDefinition> response = client.getProcessDefinition(definitionId);
            FlowableProcessDefinition definition = response != null ? response.getBody() : null;
            if (response == null || response.getStatusCode() == null
                    || !response.getStatusCode().is2xxSuccessful() || definition == null) {
                return;
            }
            if (data.getProcessDefinitionKey() == null) {
                data.setProcessDefinitionKey(definition.getKey());
            }
            if (data.getProcessDefinitionVersion() == null) {
                data.setProcessDefinitionVersion(definition.getVersion());
            }
        } catch (Exception e) {
            log.warn("Unable to load process definition '{}' for historic process instance key/version: {}",
                    definitionId, e.getMessage());
        }
    }

    protected long loadTotalOrMinusOne(FlowableProcessApiClient client,
                                       FlowableProcessInstanceQueryRequest request) {
        ResponseEntity<FlowableDataResponse<FlowableProcessInstance>> response = client.queryProcessInstances(
                request, 0, 1, null, null);
        if (response == null || response.getBody() == null || !response.getStatusCode().is2xxSuccessful()) {
            return -1;
        }
        return response.getBody().getTotal();
    }

    protected void applyTenant(FlowableProcessInstanceQueryRequest request, @Nullable String tenantId) {
        if (tenantId != null) {
            request.setTenantId(tenantId);
        }
    }

    protected void applyHistoricTenant(FlowableHistoricProcessInstanceQueryRequest request,
                                       @Nullable String tenantId) {
        if (tenantId != null) {
            request.setTenantId(tenantId);
        }
    }

    protected boolean tenantsEqual(@Nullable String first, @Nullable String second) {
        return Objects.equals(first != null ? first : "", second != null ? second : "");
    }

    protected List<RuntimeProcessInstanceData> mapRuntimeInstances(
            @Nullable Collection<FlowableProcessInstance> instances,
            @Nullable Set<String> incidentInstanceIds) {
        if (instances == null) {
            return List.of();
        }
        return instances.stream()
                .filter(Objects::nonNull)
                .map(instance -> {
                    RuntimeProcessInstanceData data = processInstanceMapper.toRuntimeProcessInstanceData(instance);
                    if (data != null && incidentInstanceIds != null && instance.getId() != null) {
                        data.setHasIncidents(incidentInstanceIds.contains(instance.getId()));
                    }
                    return data;
                })
                .toList();
    }

    @Nullable
    protected String toIsoDate(@Nullable OffsetDateTime value) {
        return value != null ? value.toInstant().toString() : null;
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
        int versionPartIndex = parts.length - 2;
        try {
            Integer.parseInt(parts[versionPartIndex]);
        } catch (NumberFormatException e) {
            return null;
        }
        String key = String.join(":", Arrays.copyOf(parts, versionPartIndex));
        return key.isEmpty() ? null : key;
    }

    @Nullable
    protected OffsetDateTime parseDateTime(@Nullable String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value, FlowableDateFormats.OFFSET_DATE_TIME)
                    .withOffsetSameInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    protected boolean isNotFound(Throwable error) {
        return FlowableFeignErrors.isNotFound(error);
    }

    @Nullable
    protected String textFilter(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? value : null;
    }

    @Nullable
    protected String likeFilter(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? "%" + value + "%" : null;
    }

    @Nullable
    protected Set<String> toLinkedSet(@Nullable Collection<String> values) {
        if (CollectionUtils.isEmpty(values)) {
            return null;
        }
        Set<String> result = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null) {
                result.add(value);
            }
        }
        return result.isEmpty() ? null : result;
    }

    @Nullable
    protected List<String> toDistinctList(@Nullable Collection<String> values) {
        if (CollectionUtils.isEmpty(values)) {
            return null;
        }
        List<String> result = values.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        return result.isEmpty() ? null : result;
    }
}
