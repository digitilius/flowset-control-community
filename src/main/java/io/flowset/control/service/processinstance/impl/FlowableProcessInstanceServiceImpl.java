/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.processinstance.impl;

import feign.utils.ExceptionUtils;
import io.flowset.control.entity.batch.BatchData;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.ProcessInstanceFilter;
import io.flowset.control.entity.processinstance.ProcessInstanceData;
import io.flowset.control.entity.processinstance.RuntimeProcessInstanceData;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.mapper.FlowableProcessInstanceMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableProcessInstanceQueryRequest;
import io.flowset.control.restsupport.flowable.FlowableQueries;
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

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static io.flowset.control.util.ExceptionUtils.isConnectionError;

/**
 * Flowable process-instance adapter. Runtime reads use the query endpoint; Flowable has no incidents resource and
 * resolves no tenant for an empty tenant id. History and write operations are implemented in later phases.
 */
@EngineServiceDelegate
@Service("control_FlowableProcessInstanceService")
@Slf4j
public class FlowableProcessInstanceServiceImpl implements ProcessInstanceService {

    protected static final int UNPAGED_PAGE_SIZE = 500;
    protected static final String PHASE_4_WRITE_MESSAGE =
            "Flowable process instance write operations are implemented in phase 4";
    protected static final Map<String, String> RUNTIME_SORT_PROPERTIES = Map.of(
            "id", "id",
            "instanceId", "id",
            "processDefinitionId", "processDefinitionId",
            "processDefinitionKey", "processDefinitionKey",
            "businessKey", "businessKey",
            "startTime", "startTime",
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
        return List.of();
    }

    @Override
    public List<RuntimeProcessInstanceData> findAllRuntimeInstances(ProcessInstanceLoadContext loadContext) {
        try {
            ProcessInstanceFilter filter = loadContext.getFilter();
            if (isWithIncidentsFilter(filter)) {
                log.warn("Flowable does not support process instance incidents; returning no runtime process instances");
                return List.of();
            }

            FlowableProcessInstanceQueryRequest request = buildRuntimeQueryRequest(
                    filter, engineTenantProvider.getCurrentUserTenantId());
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
            return mapRuntimeInstances(instances);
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
        return 0;
    }

    @Override
    public long getRuntimeInstancesCount(ProcessInstanceFilter filter) {
        try {
            if (isWithIncidentsFilter(filter)) {
                log.warn("Flowable does not support process instance incidents; returning zero runtime process instances count");
                return 0;
            }

            FlowableProcessInstanceQueryRequest request = buildRuntimeQueryRequest(
                    filter, engineTenantProvider.getCurrentUserTenantId());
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
        return null;
    }

    @Override
    public ProcessInstanceData startProcessByDefinitionId(String processDefinitionId,
                                                          Collection<VariableInstanceData> variableInstances,
                                                          @Nullable String businessKey) {
        throw new UnsupportedOperationException(PHASE_4_WRITE_MESSAGE);
    }

    @Override
    public void suspendById(String processInstanceId) {
        throw new UnsupportedOperationException(PHASE_4_WRITE_MESSAGE);
    }

    @Override
    public void activateById(String processInstanceId) {
        throw new UnsupportedOperationException(PHASE_4_WRITE_MESSAGE);
    }

    @Override
    public void terminateById(String processInstanceId) {
        throw new UnsupportedOperationException(PHASE_4_WRITE_MESSAGE);
    }

    @Nullable
    @Override
    public BatchData terminateByIdsAsync(ProcessInstanceBulkTerminateContext context) {
        throw new UnsupportedOperationException(PHASE_4_WRITE_MESSAGE);
    }

    @Nullable
    @Override
    public BatchData activateByIdsAsync(List<String> processInstancesIds) {
        throw new UnsupportedOperationException(PHASE_4_WRITE_MESSAGE);
    }

    @Nullable
    @Override
    public BatchData suspendByIdsAsync(List<String> processInstancesIds) {
        throw new UnsupportedOperationException(PHASE_4_WRITE_MESSAGE);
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
        BpmEngine engine = engineService.getSelectedEngine();
        if (engine == null) {
            throw new EngineNotSelectedException("BPM engine not selected");
        }

        FeignClientCreationContext<FlowableProcessApiClient> context =
                new FeignClientCreationContext<>(FlowableProcessApiClient.class)
                        .setUrl(engine.getBaseUrl())
                        .setErrorDecoder(errorDecoder)
                        .setRequestInterceptor(engineAuthenticator.createLockAwareAuthInterceptor(engine));
        return feignClientProvider.createClient(context);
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

    protected boolean isWithIncidentsFilter(@Nullable ProcessInstanceFilter filter) {
        return filter != null && Boolean.TRUE.equals(filter.getWithIncidents());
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

    protected List<RuntimeProcessInstanceData> mapRuntimeInstances(
            @Nullable Collection<FlowableProcessInstance> instances) {
        if (instances == null) {
            return List.of();
        }
        return instances.stream()
                .filter(Objects::nonNull)
                .map(processInstanceMapper::toRuntimeProcessInstanceData)
                .toList();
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
}
