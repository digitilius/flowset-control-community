/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.variable.impl;

import feign.FeignException;
import feign.utils.ExceptionUtils;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.VariableFilter;
import io.flowset.control.entity.variable.HistoricVariableInstanceData;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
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
import io.flowset.control.restsupport.flowable.ByteArrayMultipartFile;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableQueries;
import io.flowset.control.restsupport.flowable.FlowableRestVariable;
import io.flowset.control.restsupport.flowable.FlowableVariableInstanceResponse;
import io.flowset.control.restsupport.flowable.FlowableVariableQueryRequest;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.variable.FlowableVariableUtils;
import io.flowset.control.service.engine.EngineServiceDelegate;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.variable.FlowableVariableIdCodec;
import io.flowset.control.service.variable.VariableLoadContext;
import io.flowset.control.service.variable.VariableService;
import io.jmix.core.Sort;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static io.flowset.control.util.ExceptionUtils.isConnectionError;

/**
 * Flowable variable adapter. Runtime reads use the variable instance query endpoint and the binary data endpoint;
 * historic reads use the historic variable instance query endpoint. Writes use execution and process-instance variable
 * endpoints, including multipart binary uploads.
 * <p>
 * Flowable variable queries have no tenant filter, so the current user tenant is enforced through the process-instance
 * tenant: directly when a process instance filter is present, otherwise by loading, filtering and paging client-side.
 */
@EngineServiceDelegate
@Service("control_FlowableVariableService")
@Slf4j
public class FlowableVariableServiceImpl implements VariableService {

    protected static final int UNPAGED_PAGE_SIZE = 500;
    protected static final int TARGETED_LOOKUP_SIZE = 500;
    protected static final Map<String, String> SORT_PROPERTIES = Map.of(
            "name", "variableName",
            "processInstanceId", "processInstanceId");
    protected static final Set<String> SCOPE_ACTIVITY_TYPES = Set.of(
            "subProcess", "eventSubProcess", "transaction", "adhocSubProcess");

    protected final EngineService engineService;
    protected final FeignClientProvider feignClientProvider;
    protected final EngineAuthenticator engineAuthenticator;
    protected final FlowableFeignErrorDecoder errorDecoder;
    protected final EngineTenantProvider engineTenantProvider;
    protected final FlowableVariableMapper variableMapper;

    public FlowableVariableServiceImpl(EngineService engineService,
                                       FeignClientProvider feignClientProvider,
                                       EngineAuthenticator engineAuthenticator,
                                       FlowableFeignErrorDecoder errorDecoder,
                                       EngineTenantProvider engineTenantProvider,
                                       FlowableVariableMapper variableMapper) {
        this.engineService = engineService;
        this.feignClientProvider = feignClientProvider;
        this.engineAuthenticator = engineAuthenticator;
        this.errorDecoder = errorDecoder;
        this.engineTenantProvider = engineTenantProvider;
        this.variableMapper = variableMapper;
    }

    @Override
    public List<VariableInstanceData> findRuntimeVariables(VariableLoadContext loadContext) {
        try {
            VariableFilter filter = loadContext != null ? loadContext.getFilter() : null;
            Sort sort = loadContext != null ? loadContext.getSort() : null;
            Integer firstResult = loadContext != null ? loadContext.getFirstResult() : null;
            Integer maxResults = loadContext != null ? loadContext.getMaxResults() : null;
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();

            String processInstanceFilter = filter != null ? textFilter(filter.getProcessInstanceId()) : null;
            if (tenantId != null && processInstanceFilter != null
                    && !isProcessInstanceTenant(client, processInstanceFilter, tenantId, new HashMap<>())) {
                log.warn("Process instance '{}' is not available for the current tenant", processInstanceFilter);
                return List.of();
            }

            ScopedVariableQuery scopedQuery = resolveScopedVariableQuery(filter, client);
            if (scopedQuery == null) {
                return List.of();
            }
            FlowableVariableQueryRequest request = scopedQuery.request();

            if (scopedQuery.scope()) {
                List<FlowableVariableInstanceResponse> rows =
                        loadRuntimeVariablesForExecutions(client, request, scopedQuery.executionIds());
                if (rows == null) {
                    return List.of();
                }
                rows = deduplicateVariables(rows);
                if (tenantId != null && request.getProcessInstanceId() == null) {
                    rows = filterByProcessInstanceTenant(client, rows, tenantId);
                }
                rows = applyClientSorting(rows, sort);
                rows = applyClientPaging(rows, firstResult, maxResults);
                return mapRuntimeVariables(rows);
            }

            List<FlowableVariableInstanceResponse> rows;
            if (tenantId != null && request.getProcessInstanceId() == null) {
                rows = loadAllVariablePages(client, request, sort);
                if (rows == null) {
                    return List.of();
                }
                rows = filterByProcessInstanceTenant(client, rows, tenantId);
                rows = applyClientSorting(rows, sort);
                rows = applyClientPaging(rows, firstResult, maxResults);
            } else if (firstResult != null && maxResults != null) {
                FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                        firstResult, maxResults, sort, SORT_PROPERTIES);
                FlowableDataResponse<FlowableVariableInstanceResponse> response = loadPage(client, request, page);
                if (response == null) {
                    return List.of();
                }
                rows = response.getData();
            } else {
                rows = loadAllVariablePages(client, request, sort);
                if (rows == null) {
                    return List.of();
                }
            }
            return mapRuntimeVariables(rows);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load runtime variables because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load runtime variables because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            if (isNotFound(e)) {
                log.error("Unable to load runtime variables because they were not found: {}", e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public long getRuntimeVariablesCount(@Nullable VariableFilter filter) {
        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();

            String processInstanceFilter = filter != null ? textFilter(filter.getProcessInstanceId()) : null;
            if (tenantId != null && processInstanceFilter != null
                    && !isProcessInstanceTenant(client, processInstanceFilter, tenantId, new HashMap<>())) {
                log.warn("Process instance '{}' is not available for the current tenant", processInstanceFilter);
                return 0;
            }

            ScopedVariableQuery scopedQuery = resolveScopedVariableQuery(filter, client);
            if (scopedQuery == null) {
                return 0;
            }
            FlowableVariableQueryRequest request = scopedQuery.request();

            if (scopedQuery.scope()) {
                List<FlowableVariableInstanceResponse> rows =
                        loadRuntimeVariablesForExecutions(client, request, scopedQuery.executionIds());
                if (rows == null) {
                    return 0;
                }
                rows = deduplicateVariables(rows);
                if (tenantId != null && request.getProcessInstanceId() == null) {
                    rows = filterByProcessInstanceTenant(client, rows, tenantId);
                }
                return rows.size();
            }

            if (tenantId != null && request.getProcessInstanceId() == null) {
                List<FlowableVariableInstanceResponse> rows = loadAllVariablePages(client, request, null);
                if (rows == null) {
                    return 0;
                }
                return filterByProcessInstanceTenant(client, rows, tenantId).size();
            }

            FlowableDataResponse<FlowableVariableInstanceResponse> response =
                    loadPage(client, request, FlowableQueries.list(0, 1));
            return response != null ? response.getTotal() : 0;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load runtime variables count because BPM engine not selected");
                return 0;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load runtime variables count because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            if (isNotFound(e)) {
                log.error("Unable to load runtime variables count because they were not found: {}", e.getMessage());
                return 0;
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public VariableInstanceData findRuntimeVariableById(String variableInstanceId) {
        boolean composite = FlowableVariableIdCodec.isComposite(variableInstanceId);
        FlowableVariableIdCodec.FlowableVariableId decodedId = null;
        if (composite) {
            decodedId = FlowableVariableIdCodec.decode(variableInstanceId);
            if (decodedId == null) {
                log.warn("Unable to load runtime variable because id '{}' is malformed", variableInstanceId);
                return null;
            }
        }

        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();

            FlowableVariableInstanceResponse matched;
            if (composite) {
                FlowableVariableQueryRequest request = buildTargetedQueryRequest(decodedId);
                FlowableDataResponse<FlowableVariableInstanceResponse> response =
                        loadPage(client, request, FlowableQueries.list(0, TARGETED_LOOKUP_SIZE));
                if (response == null) {
                    log.warn("Unable to load runtime variable by id '{}' because no response was returned",
                            variableInstanceId);
                    return null;
                }
                matched = findMatchingRow(response.getData(), decodedId);
            } else {
                matched = findRuntimeVariableByScanning(client, variableInstanceId);
            }

            if (matched == null) {
                log.warn("Runtime variable by id '{}' not found", variableInstanceId);
                return null;
            }
            if (tenantId != null
                    && !isProcessInstanceTenant(client, matched.getProcessInstanceId(), tenantId, new HashMap<>())) {
                log.warn("Runtime variable by id '{}' belongs to another tenant", variableInstanceId);
                return null;
            }
            return variableMapper.toVariableInstanceData(matched);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load runtime variable by id '{}' because BPM engine not selected",
                        variableInstanceId);
                return null;
            }
            if (isNotFound(e)) {
                log.warn("Runtime variable by id '{}' not found: {}", variableInstanceId, e.getMessage());
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load runtime variable by id '{}' because of connection error: {}",
                        variableInstanceId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public Resource getVariableInstanceBinary(String variableInstanceId) {
        try {
            FlowableProcessApiClient client = createClient();
            ResponseEntity<byte[]> response = client.getVariableInstanceBinary(variableInstanceId);
            if (response == null || response.getStatusCode() == null
                    || !response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                log.warn("Unable to load binary data of variable instance '{}' because it was not returned",
                        variableInstanceId);
                return null;
            }
            return new ByteArrayResource(response.getBody());
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load binary data of variable instance '{}' because BPM engine not selected",
                        variableInstanceId);
                return null;
            }
            if (isNotFound(e) || isBinaryDataNotFound(e)) {
                log.warn("Binary data of variable instance '{}' not found: {}", variableInstanceId, e.getMessage());
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load binary data of variable instance '{}' because of connection error: {}",
                        variableInstanceId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public List<HistoricVariableInstanceData> findHistoricVariables(VariableLoadContext loadContext) {
        try {
            VariableFilter filter = loadContext != null ? loadContext.getFilter() : null;
            Sort sort = loadContext != null ? loadContext.getSort() : null;
            Integer firstResult = loadContext != null ? loadContext.getFirstResult() : null;
            Integer maxResults = loadContext != null ? loadContext.getMaxResults() : null;
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();

            String processInstanceFilter = filter != null ? textFilter(filter.getProcessInstanceId()) : null;
            if (tenantId != null && processInstanceFilter != null
                    && !isProcessInstanceTenant(client, processInstanceFilter, tenantId, new HashMap<>())) {
                log.warn("Process instance '{}' is not available for the current tenant", processInstanceFilter);
                return List.of();
            }

            ScopedVariableQuery scopedQuery = resolveScopedVariableQuery(filter, client);
            if (scopedQuery == null) {
                return List.of();
            }
            FlowableVariableQueryRequest request = scopedQuery.request();

            if (scopedQuery.scope()) {
                List<FlowableVariableInstanceResponse> rows =
                        loadHistoricVariablesForExecutions(client, request, scopedQuery.executionIds());
                if (rows == null) {
                    return List.of();
                }
                rows = deduplicateVariables(rows);
                if (tenantId != null && request.getProcessInstanceId() == null) {
                    rows = filterByProcessInstanceTenant(client, rows, tenantId);
                }
                rows = applyClientSorting(rows, sort);
                rows = applyClientPaging(rows, firstResult, maxResults);
                return mapHistoricVariables(rows);
            }

            List<FlowableVariableInstanceResponse> rows;
            if (tenantId != null && request.getProcessInstanceId() == null) {
                rows = loadAllHistoricVariablePages(client, request, sort);
                if (rows == null) {
                    return List.of();
                }
                rows = filterByProcessInstanceTenant(client, rows, tenantId);
                rows = applyClientSorting(rows, sort);
                rows = applyClientPaging(rows, firstResult, maxResults);
            } else if (firstResult != null && maxResults != null) {
                FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                        firstResult, maxResults, sort, SORT_PROPERTIES);
                FlowableDataResponse<FlowableVariableInstanceResponse> response =
                        loadHistoricPage(client, request, page);
                if (response == null) {
                    return List.of();
                }
                rows = response.getData();
            } else {
                rows = loadAllHistoricVariablePages(client, request, sort);
                if (rows == null) {
                    return List.of();
                }
            }
            return mapHistoricVariables(rows);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load historic variables because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic variables because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            if (isNotFound(e)) {
                log.error("Unable to load historic variables because they were not found: {}", e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public long getHistoricVariablesCount(@Nullable VariableFilter filter) {
        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();

            String processInstanceFilter = filter != null ? textFilter(filter.getProcessInstanceId()) : null;
            if (tenantId != null && processInstanceFilter != null
                    && !isProcessInstanceTenant(client, processInstanceFilter, tenantId, new HashMap<>())) {
                log.warn("Process instance '{}' is not available for the current tenant", processInstanceFilter);
                return 0;
            }

            ScopedVariableQuery scopedQuery = resolveScopedVariableQuery(filter, client);
            if (scopedQuery == null) {
                return 0;
            }
            FlowableVariableQueryRequest request = scopedQuery.request();

            if (scopedQuery.scope()) {
                List<FlowableVariableInstanceResponse> rows =
                        loadHistoricVariablesForExecutions(client, request, scopedQuery.executionIds());
                if (rows == null) {
                    return 0;
                }
                rows = deduplicateVariables(rows);
                if (tenantId != null && request.getProcessInstanceId() == null) {
                    rows = filterByProcessInstanceTenant(client, rows, tenantId);
                }
                return rows.size();
            }

            if (tenantId != null && request.getProcessInstanceId() == null) {
                List<FlowableVariableInstanceResponse> rows = loadAllHistoricVariablePages(client, request, null);
                if (rows == null) {
                    return 0;
                }
                return filterByProcessInstanceTenant(client, rows, tenantId).size();
            }

            FlowableDataResponse<FlowableVariableInstanceResponse> response =
                    loadHistoricPage(client, request, FlowableQueries.list(0, 1));
            return response != null ? response.getTotal() : 0;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load historic variables count because BPM engine not selected");
                return 0;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic variables count because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            if (isNotFound(e)) {
                log.error("Unable to load historic variables count because they were not found: {}", e.getMessage());
                return 0;
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public HistoricVariableInstanceData findHistoricVariableById(String variableInstanceId) {
        boolean composite = FlowableVariableIdCodec.isComposite(variableInstanceId);
        FlowableVariableIdCodec.FlowableVariableId decodedId = null;
        if (composite) {
            decodedId = FlowableVariableIdCodec.decode(variableInstanceId);
            if (decodedId == null) {
                log.warn("Unable to load historic variable because id '{}' is malformed", variableInstanceId);
                return null;
            }
        }

        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();

            FlowableVariableInstanceResponse matched;
            if (composite) {
                FlowableVariableQueryRequest request = buildTargetedQueryRequest(decodedId);
                FlowableDataResponse<FlowableVariableInstanceResponse> response =
                        loadHistoricPage(client, request, FlowableQueries.list(0, TARGETED_LOOKUP_SIZE));
                if (response == null) {
                    log.warn("Unable to load historic variable by id '{}' because no response was returned",
                            variableInstanceId);
                    return null;
                }
                matched = findMatchingRow(response.getData(), decodedId);
            } else {
                matched = findHistoricVariableByScanning(client, variableInstanceId);
            }

            if (matched == null) {
                log.warn("Historic variable by id '{}' not found", variableInstanceId);
                return null;
            }
            if (tenantId != null
                    && !isProcessInstanceTenant(client, matched.getProcessInstanceId(), tenantId, new HashMap<>())) {
                log.warn("Historic variable by id '{}' belongs to another tenant", variableInstanceId);
                return null;
            }
            return variableMapper.toHistoricVariableInstanceData(matched);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load historic variable by id '{}' because BPM engine not selected",
                        variableInstanceId);
                return null;
            }
            if (isNotFound(e)) {
                log.warn("Historic variable by id '{}' not found: {}", variableInstanceId, e.getMessage());
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic variable by id '{}' because of connection error: {}",
                        variableInstanceId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public void updateVariableLocal(VariableInstanceData variableInstanceData) {
        String executionId = variableInstanceData.getExecutionId();
        Objects.requireNonNull(executionId, "executionId can not be null");

        try {
            FlowableRestVariable restVariable = FlowableVariableUtils.createWritableRestVariable(variableInstanceData);
            FlowableProcessApiClient client = createClient();
            if (BooleanUtils.isTrue(variableInstanceData.getLocal())) {
                client.upsertExecutionVariables(executionId, List.of(restVariable));
            } else {
                client.upsertProcessInstanceVariables(executionId, List.of(stripExecutionScope(restVariable)));
            }
        } catch (Exception e) {
            handleWriteException("update local variable " + variableInstanceData.getName(), e);
        }
    }

    @Override
    public void removeVariableLocal(VariableInstanceData variableInstanceData) {
        try {
            deleteRuntimeVariable(createClient(), variableInstanceData);
        } catch (Exception e) {
            handleWriteException("remove local variable " + variableInstanceData.getName(), e);
        }
    }

    @Override
    public void removeVariablesLocal(Set<VariableInstanceData> variableItems) {
        if (variableItems == null || variableItems.isEmpty()) {
            return;
        }
        try {
            FlowableProcessApiClient client = createClient();
            for (VariableInstanceData variableItem : variableItems) {
                deleteRuntimeVariable(client, variableItem);
            }
        } catch (Exception e) {
            handleWriteException("remove local variables", e);
        }
    }

    @Override
    public void updateVariableBinary(VariableInstanceData variableInstanceData, File data) {
        String executionId = variableInstanceData.getExecutionId();
        Objects.requireNonNull(executionId, "executionId can not be null");
        Objects.requireNonNull(data, "data can not be null");

        try {
            byte[] bytes = Files.readAllBytes(data.toPath());
            String name = variableInstanceData.getName();
            if (StringUtils.isBlank(name)) {
                throw new IllegalArgumentException("Variable name must not be blank");
            }
            String type = FlowableVariableUtils.resolveFlowableBinaryType(variableInstanceData.getType());
            ByteArrayMultipartFile file = new ByteArrayMultipartFile(data.getName(), bytes);
            String scope = BooleanUtils.isTrue(variableInstanceData.getLocal())
                    ? FlowableVariableUtils.SCOPE_LOCAL : null;

            FlowableProcessApiClient client = createClient();
            if (BooleanUtils.isTrue(variableInstanceData.getLocal())) {
                try {
                    client.createExecutionBinaryVariable(executionId, name, type, scope, file);
                } catch (RuntimeException createError) {
                    if (isConflict(createError)) {
                        client.updateExecutionBinaryVariable(executionId, name, name, type, scope, file);
                    } else {
                        throw createError;
                    }
                }
            } else {
                try {
                    client.createProcessInstanceBinaryVariable(executionId, name, type, file);
                } catch (RuntimeException createError) {
                    if (isConflict(createError)) {
                        client.updateProcessInstanceBinaryVariable(executionId, name, name, type, file);
                    } else {
                        throw createError;
                    }
                }
            }
        } catch (IOException ioException) {
            throw new IllegalStateException("Unable to read binary variable file for '"
                    + variableInstanceData.getName() + '\'', ioException);
        } catch (Exception e) {
            handleWriteException("update binary variable " + variableInstanceData.getName(), e);
        }
    }

    protected void deleteRuntimeVariable(FlowableProcessApiClient client, VariableInstanceData variableInstanceData) {
        String executionId = variableInstanceData.getExecutionId();
        Objects.requireNonNull(executionId, "executionId can not be null");
        String name = variableInstanceData.getName();
        if (StringUtils.isBlank(name)) {
            throw new IllegalArgumentException("Variable name must not be blank");
        }

        if (BooleanUtils.isTrue(variableInstanceData.getLocal())) {
            client.deleteExecutionVariable(executionId, name, FlowableVariableUtils.SCOPE_LOCAL);
        } else {
            client.deleteProcessInstanceVariable(executionId, name, null);
        }
    }

    protected FlowableRestVariable stripExecutionScope(FlowableRestVariable variable) {
        FlowableRestVariable copy = new FlowableRestVariable();
        copy.setName(variable.getName());
        copy.setType(variable.getType());
        copy.setValue(variable.getValue());
        return copy;
    }

    protected void handleWriteException(String action, Exception e) {
        Throwable rootCause = ExceptionUtils.getRootCause(e);
        if (isConnectionError(rootCause)) {
            log.error("Unable {} because of connection error: {}", action, e.getMessage());
            throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
        }
        if (e instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        throw new IllegalStateException("Unable " + action, e);
    }

    protected boolean isConflict(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof FeignException feignException && feignException.status() == 409) {
                return true;
            }
            if (current instanceof RemoteProcessEngineException remoteException
                    && StringUtils.containsIgnoreCase(remoteException.getEngineExceptionType(), "Conflict")) {
                return true;
            }
            Throwable cause = current.getCause();
            if (cause == current) {
                break;
            }
            current = cause;
        }
        return false;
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

    @Nullable
    protected ScopedVariableQuery resolveScopedVariableQuery(@Nullable VariableFilter filter,
                                                             FlowableProcessApiClient client) {
        FlowableVariableQueryRequest request = new FlowableVariableQueryRequest();
        if (filter == null) {
            return new ScopedVariableQuery(request, false, List.of());
        }
        request.setProcessInstanceId(textFilter(filter.getProcessInstanceId()));
        request.setVariableName(textFilter(filter.getVariableName()));

        String executionId = textFilter(filter.getVariableScopeId());
        if (executionId == null) {
            executionId = textFilter(filter.getExecutionId());
        }
        if (executionId == null) {
            String activityInstanceId = textFilter(filter.getActivityInstanceId());
            if (activityInstanceId != null) {
                ActivityExecutionScope scope = resolveActivityExecutionScope(
                        client, activityInstanceId, request.getProcessInstanceId());
                if (scope.isNotFound()) {
                    return null;
                }
                if (scope.scope()) {
                    return new ScopedVariableQuery(request, true, scope.executionIds());
                }
                request.setExecutionId(scope.executionIds().getFirst());
                return new ScopedVariableQuery(request, false, List.of());
            }
        }
        request.setExecutionId(executionId);
        return new ScopedVariableQuery(request, false, List.of());
    }

    protected ActivityExecutionScope resolveActivityExecutionScope(FlowableProcessApiClient client,
                                                                   String activityInstanceId,
                                                                   @Nullable String processInstanceId) {
        FlowableHistoricActivityInstance activity =
                findActivityInstance(client, activityInstanceId, processInstanceId);
        if (activity == null || StringUtils.isBlank(activity.getExecutionId())) {
            return ActivityExecutionScope.none();
        }
        String executionId = activity.getExecutionId();
        List<FlowableExecution> children = loadChildExecutions(client, executionId);
        boolean scope = (activity.getActivityType() != null
                && SCOPE_ACTIVITY_TYPES.contains(activity.getActivityType())) || !children.isEmpty();
        if (!scope) {
            return new ActivityExecutionScope(List.of(executionId), false);
        }

        LinkedHashSet<String> executionIds = new LinkedHashSet<>();
        executionIds.add(executionId);
        LinkedHashSet<String> childIds = new LinkedHashSet<>();
        for (FlowableExecution child : children) {
            if (child != null && StringUtils.isNotBlank(child.getId())) {
                childIds.add(child.getId());
            }
        }
        executionIds.addAll(childIds);
        for (String childId : childIds) {
            for (FlowableExecution descendant : loadChildExecutions(client, childId)) {
                if (descendant != null && StringUtils.isNotBlank(descendant.getId())) {
                    executionIds.add(descendant.getId());
                }
            }
        }
        return new ActivityExecutionScope(List.copyOf(executionIds), true);
    }

    protected List<FlowableExecution> loadChildExecutions(FlowableProcessApiClient client, String parentId) {
        List<FlowableExecution> result = new ArrayList<>();
        FlowableExecutionQueryRequest request = new FlowableExecutionQueryRequest();
        request.setParentId(parentId);
        try {
            int start = 0;
            while (true) {
                FlowableQueries.FlowableListQuery page = FlowableQueries.list(start, UNPAGED_PAGE_SIZE);
                ResponseEntity<FlowableDataResponse<FlowableExecution>> response =
                        client.queryExecutions(request, page.start(), page.size(), page.sort(), page.order());
                if (response == null || response.getStatusCode() == null
                        || !response.getStatusCode().is2xxSuccessful()) {
                    return result;
                }
                FlowableDataResponse<FlowableExecution> body = response.getBody();
                if (body == null || body.getData() == null) {
                    return result;
                }
                List<FlowableExecution> data = body.getData();
                result.addAll(data);
                if (data.isEmpty() || result.size() >= body.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                    return result;
                }
                start += data.size();
            }
        } catch (RuntimeException e) {
            if (isNotFound(e)) {
                return List.of();
            }
            throw e;
        }
    }

    @Nullable
    protected List<FlowableVariableInstanceResponse> loadRuntimeVariablesForExecutions(
            FlowableProcessApiClient client,
            FlowableVariableQueryRequest baseRequest,
            List<String> executionIds) {
        List<FlowableVariableInstanceResponse> result = new ArrayList<>();
        for (String executionId : executionIds) {
            FlowableVariableQueryRequest request = copyQueryRequest(baseRequest);
            request.setExecutionId(executionId);
            List<FlowableVariableInstanceResponse> rows = loadAllVariablePages(client, request, null);
            if (rows == null) {
                return null;
            }
            result.addAll(rows);
        }
        return result;
    }

    @Nullable
    protected List<FlowableVariableInstanceResponse> loadHistoricVariablesForExecutions(
            FlowableProcessApiClient client,
            FlowableVariableQueryRequest baseRequest,
            List<String> executionIds) {
        List<FlowableVariableInstanceResponse> result = new ArrayList<>();
        for (String executionId : executionIds) {
            FlowableVariableQueryRequest request = copyQueryRequest(baseRequest);
            request.setExecutionId(executionId);
            List<FlowableVariableInstanceResponse> rows = loadAllHistoricVariablePages(client, request, null);
            if (rows == null) {
                return null;
            }
            result.addAll(rows);
        }
        return result;
    }

    protected FlowableVariableQueryRequest copyQueryRequest(FlowableVariableQueryRequest source) {
        FlowableVariableQueryRequest copy = new FlowableVariableQueryRequest();
        copy.setExcludeTaskVariables(source.getExcludeTaskVariables());
        copy.setTaskId(source.getTaskId());
        copy.setExecutionId(source.getExecutionId());
        copy.setProcessInstanceId(source.getProcessInstanceId());
        copy.setVariableName(source.getVariableName());
        copy.setVariableNameLike(source.getVariableNameLike());
        copy.setExcludeLocalVariables(source.getExcludeLocalVariables());
        return copy;
    }

    protected List<FlowableVariableInstanceResponse> deduplicateVariables(
            List<FlowableVariableInstanceResponse> rows) {
        Map<Object, FlowableVariableInstanceResponse> uniqueRows = new LinkedHashMap<>();
        for (FlowableVariableInstanceResponse row : rows) {
            if (row == null) {
                continue;
            }
            Object key = row.getId() != null ? row.getId() : row;
            uniqueRows.putIfAbsent(key, row);
        }
        return new ArrayList<>(uniqueRows.values());
    }

    @Nullable
    protected FlowableVariableQueryRequest buildQueryRequest(@Nullable VariableFilter filter,
                                                             FlowableProcessApiClient client) {
        FlowableVariableQueryRequest request = new FlowableVariableQueryRequest();
        if (filter == null) {
            return request;
        }
        request.setProcessInstanceId(textFilter(filter.getProcessInstanceId()));
        request.setVariableName(textFilter(filter.getVariableName()));

        String executionId = textFilter(filter.getVariableScopeId());
        if (executionId == null) {
            executionId = textFilter(filter.getExecutionId());
        }
        if (executionId == null) {
            String activityInstanceId = textFilter(filter.getActivityInstanceId());
            if (activityInstanceId != null) {
                executionId = findActivityInstanceExecutionId(
                        client, activityInstanceId, request.getProcessInstanceId());
                if (executionId == null) {
                    return null;
                }
            }
        }
        request.setExecutionId(executionId);
        return request;
    }

    @Nullable
    protected FlowableHistoricActivityInstance findActivityInstance(FlowableProcessApiClient client,
                                                                    String activityInstanceId,
                                                                    @Nullable String processInstanceId) {
        try {
            Map<String, String> body = new LinkedHashMap<>();
            body.put("activityInstanceId", activityInstanceId);
            if (StringUtils.isNotBlank(processInstanceId)) {
                body.put("processInstanceId", processInstanceId);
            }
            ResponseEntity<FlowableDataResponse<FlowableHistoricActivityInstance>> response =
                    client.queryHistoricActivityInstances(body, 0, 1);
            if (response == null || response.getStatusCode() == null
                    || !response.getStatusCode().is2xxSuccessful()) {
                return null;
            }
            FlowableDataResponse<FlowableHistoricActivityInstance> responseBody = response.getBody();
            if (responseBody == null || responseBody.getData() == null) {
                return null;
            }
            for (FlowableHistoricActivityInstance instance : responseBody.getData()) {
                if (instance != null && StringUtils.isNotBlank(instance.getExecutionId())) {
                    return instance;
                }
            }
            return null;
        } catch (RuntimeException e) {
            if (isNotFound(e)) {
                return null;
            }
            throw e;
        }
    }

    @Nullable
    protected String findActivityInstanceExecutionId(FlowableProcessApiClient client,
                                                     String activityInstanceId,
                                                     @Nullable String processInstanceId) {
        FlowableHistoricActivityInstance instance =
                findActivityInstance(client, activityInstanceId, processInstanceId);
        return instance != null ? instance.getExecutionId() : null;
    }

    protected FlowableVariableQueryRequest buildTargetedQueryRequest(
            FlowableVariableIdCodec.FlowableVariableId decodedId) {
        FlowableVariableQueryRequest request = new FlowableVariableQueryRequest();
        request.setVariableName(textFilter(decodedId.name()));
        if (StringUtils.isNotBlank(decodedId.scopeId())) {
            switch (decodedId.scopeType()) {
                case FlowableVariableIdCodec.SCOPE_TASK -> request.setTaskId(decodedId.scopeId());
                case FlowableVariableIdCodec.SCOPE_EXECUTION -> request.setExecutionId(decodedId.scopeId());
                case FlowableVariableIdCodec.SCOPE_PROCESS -> request.setProcessInstanceId(decodedId.scopeId());
                default -> {
                }
            }
        }
        return request;
    }

    @Nullable
    protected FlowableVariableInstanceResponse findRuntimeVariableByScanning(FlowableProcessApiClient client,
                                                                             String variableInstanceId) {
        FlowableVariableQueryRequest request = new FlowableVariableQueryRequest();
        int start = 0;
        int scanned = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(start, UNPAGED_PAGE_SIZE);
            FlowableDataResponse<FlowableVariableInstanceResponse> response = loadPage(client, request, page);
            if (response == null) {
                return null;
            }
            List<FlowableVariableInstanceResponse> data = response.getData();
            for (FlowableVariableInstanceResponse row : data) {
                if (row != null && Objects.equals(row.getId(), variableInstanceId)) {
                    return row;
                }
            }
            scanned += data.size();
            if (data.isEmpty() || scanned >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return null;
            }
            start += data.size();
        }
    }

    @Nullable
    protected FlowableVariableInstanceResponse findHistoricVariableByScanning(FlowableProcessApiClient client,
                                                                               String variableInstanceId) {
        FlowableVariableQueryRequest request = new FlowableVariableQueryRequest();
        int start = 0;
        int scanned = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(start, UNPAGED_PAGE_SIZE);
            FlowableDataResponse<FlowableVariableInstanceResponse> response =
                    loadHistoricPage(client, request, page);
            if (response == null) {
                return null;
            }
            List<FlowableVariableInstanceResponse> data = response.getData();
            for (FlowableVariableInstanceResponse row : data) {
                if (row != null && Objects.equals(row.getId(), variableInstanceId)) {
                    return row;
                }
            }
            scanned += data.size();
            if (data.isEmpty() || scanned >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return null;
            }
            start += data.size();
        }
    }

    @Nullable
    protected FlowableVariableInstanceResponse findMatchingRow(
            @Nullable Collection<FlowableVariableInstanceResponse> rows,
            FlowableVariableIdCodec.FlowableVariableId decodedId) {
        if (rows == null) {
            return null;
        }
        for (FlowableVariableInstanceResponse row : rows) {
            if (row != null && Objects.equals(row.getId(), decodedId.realId())) {
                return row;
            }
        }
        for (FlowableVariableInstanceResponse row : rows) {
            if (row != null && row.getVariable() != null
                    && Objects.equals(row.getVariable().getName(), decodedId.name())
                    && scopeMatches(row, decodedId)) {
                return row;
            }
        }
        return null;
    }

    protected boolean scopeMatches(FlowableVariableInstanceResponse row,
                                   FlowableVariableIdCodec.FlowableVariableId decodedId) {
        String rowScopeId = switch (decodedId.scopeType()) {
            case FlowableVariableIdCodec.SCOPE_TASK -> row.getTaskId();
            case FlowableVariableIdCodec.SCOPE_EXECUTION -> row.getExecutionId();
            case FlowableVariableIdCodec.SCOPE_PROCESS -> row.getProcessInstanceId();
            default -> null;
        };
        return Objects.equals(rowScopeId != null ? rowScopeId : "", decodedId.scopeId());
    }

    protected boolean isProcessInstanceTenant(FlowableProcessApiClient client,
                                              @Nullable String processInstanceId,
                                              String tenantId,
                                              Map<String, Optional<String>> cache) {
        if (StringUtils.isBlank(processInstanceId)) {
            return false;
        }
        Optional<String> processTenant = resolveProcessInstanceTenant(client, processInstanceId, cache);
        return processTenant.isPresent() && tenantsEqual(tenantId, processTenant.get());
    }

    protected Optional<String> resolveProcessInstanceTenant(FlowableProcessApiClient client,
                                                            String processInstanceId,
                                                            Map<String, Optional<String>> cache) {
        if (cache.containsKey(processInstanceId)) {
            return cache.get(processInstanceId);
        }
        Optional<String> result;
        try {
            ResponseEntity<FlowableHistoricProcessInstance> response =
                    client.getHistoricProcessInstance(processInstanceId);
            if (response == null || response.getStatusCode() == null
                    || !response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                result = Optional.empty();
            } else {
                String tenantId = response.getBody().getTenantId();
                result = Optional.of(tenantId != null ? tenantId : "");
            }
        } catch (RuntimeException e) {
            if (isNotFound(e)) {
                result = Optional.empty();
            } else {
                throw e;
            }
        }
        cache.put(processInstanceId, result);
        return result;
    }

    protected List<FlowableVariableInstanceResponse> filterByProcessInstanceTenant(
            FlowableProcessApiClient client,
            List<FlowableVariableInstanceResponse> rows,
            String tenantId) {
        Map<String, Optional<String>> cache = new HashMap<>();
        return rows.stream()
                .filter(Objects::nonNull)
                .filter(row -> isProcessInstanceTenant(client, row.getProcessInstanceId(), tenantId, cache))
                .toList();
    }

    @Nullable
    protected FlowableDataResponse<FlowableVariableInstanceResponse> loadPage(
            FlowableProcessApiClient client,
            FlowableVariableQueryRequest request,
            FlowableQueries.FlowableListQuery page) {
        ResponseEntity<FlowableDataResponse<FlowableVariableInstanceResponse>> response =
                client.queryVariableInstances(request, page.start(), page.size(), page.sort(), page.order());
        if (response == null || response.getStatusCode() == null || !response.getStatusCode().is2xxSuccessful()) {
            log.error("Error on variables loading, query: {}, status code: {}", request,
                    response != null ? response.getStatusCode() : null);
            return null;
        }
        FlowableDataResponse<FlowableVariableInstanceResponse> body = response.getBody();
        if (body == null) {
            log.error("Error on variables loading, query: {}: response body is empty", request);
            return null;
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    @Nullable
    protected FlowableDataResponse<FlowableVariableInstanceResponse> loadHistoricPage(
            FlowableProcessApiClient client,
            FlowableVariableQueryRequest request,
            FlowableQueries.FlowableListQuery page) {
        ResponseEntity<FlowableDataResponse<FlowableVariableInstanceResponse>> response =
                client.queryHistoricVariableInstances(request, page.start(), page.size(), page.sort(), page.order());
        if (response == null || response.getStatusCode() == null || !response.getStatusCode().is2xxSuccessful()) {
            log.error("Error on historic variables loading, query: {}, status code: {}", request,
                    response != null ? response.getStatusCode() : null);
            return null;
        }
        FlowableDataResponse<FlowableVariableInstanceResponse> body = response.getBody();
        if (body == null) {
            log.error("Error on historic variables loading, query: {}: response body is empty", request);
            return null;
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    @Nullable
    protected List<FlowableVariableInstanceResponse> loadAllHistoricVariablePages(
            FlowableProcessApiClient client,
            FlowableVariableQueryRequest request,
            @Nullable Sort sort) {
        List<FlowableVariableInstanceResponse> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                    start, UNPAGED_PAGE_SIZE, sort, SORT_PROPERTIES);
            FlowableDataResponse<FlowableVariableInstanceResponse> response =
                    loadHistoricPage(client, request, page);
            if (response == null) {
                return null;
            }
            List<FlowableVariableInstanceResponse> data = response.getData();
            result.addAll(data);

            if (data.isEmpty() || result.size() >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    @Nullable
    protected List<FlowableVariableInstanceResponse> loadAllVariablePages(
            FlowableProcessApiClient client,
            FlowableVariableQueryRequest request,
            @Nullable Sort sort) {
        List<FlowableVariableInstanceResponse> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                    start, UNPAGED_PAGE_SIZE, sort, SORT_PROPERTIES);
            FlowableDataResponse<FlowableVariableInstanceResponse> response = loadPage(client, request, page);
            if (response == null) {
                return null;
            }
            List<FlowableVariableInstanceResponse> data = response.getData();
            result.addAll(data);

            if (data.isEmpty() || result.size() >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected List<FlowableVariableInstanceResponse> applyClientSorting(
            List<FlowableVariableInstanceResponse> rows,
            @Nullable Sort sort) {
        if (rows == null || rows.isEmpty()) {
            return rows == null ? List.of() : rows;
        }
        FlowableQueries.FlowableListQuery query = FlowableQueries.list(0, 1, sort, SORT_PROPERTIES);
        if (query.sort() == null) {
            return rows;
        }
        Comparator<FlowableVariableInstanceResponse> comparator;
        if ("variableName".equals(query.sort())) {
            comparator = Comparator.comparing(
                    row -> row.getVariable() != null ? row.getVariable().getName() : null,
                    Comparator.nullsLast(Comparator.naturalOrder()));
        } else if ("processInstanceId".equals(query.sort())) {
            comparator = Comparator.comparing(
                    FlowableVariableInstanceResponse::getProcessInstanceId,
                    Comparator.nullsLast(Comparator.naturalOrder()));
        } else {
            return rows;
        }
        if (FlowableQueries.ORDER_DESC.equals(query.order())) {
            comparator = comparator.reversed();
        }
        return rows.stream()
                .filter(Objects::nonNull)
                .sorted(comparator)
                .toList();
    }

    protected List<FlowableVariableInstanceResponse> applyClientPaging(
            List<FlowableVariableInstanceResponse> rows,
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

    protected List<VariableInstanceData> mapRuntimeVariables(
            @Nullable Collection<FlowableVariableInstanceResponse> rows) {
        if (rows == null) {
            return List.of();
        }
        return rows.stream()
                .filter(Objects::nonNull)
                .map(variableMapper::toVariableInstanceData)
                .filter(Objects::nonNull)
                .toList();
    }

    protected List<HistoricVariableInstanceData> mapHistoricVariables(
            @Nullable Collection<FlowableVariableInstanceResponse> rows) {
        if (rows == null) {
            return List.of();
        }
        return rows.stream()
                .filter(Objects::nonNull)
                .map(variableMapper::toHistoricVariableInstanceData)
                .filter(Objects::nonNull)
                .toList();
    }

    protected record ScopedVariableQuery(FlowableVariableQueryRequest request,
                                          boolean scope,
                                          List<String> executionIds) {
    }

    protected record ActivityExecutionScope(List<String> executionIds, boolean scope) {

        static ActivityExecutionScope none() {
            return new ActivityExecutionScope(List.of(), false);
        }

        boolean isNotFound() {
            return executionIds.isEmpty();
        }
    }

    protected boolean tenantsEqual(@Nullable String first, @Nullable String second) {
        return Objects.equals(first != null ? first : "", second != null ? second : "");
    }

    @Nullable
    protected String textFilter(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? value : null;
    }

    protected boolean isNotFound(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof FeignException feignException && feignException.status() == 404) {
                return true;
            }
            if (current instanceof RemoteProcessEngineException remoteException
                    && (StringUtils.equalsIgnoreCase(remoteException.getEngineExceptionType(), "Not found")
                    || StringUtils.containsIgnoreCase(remoteException.getResponseMessage(), "Could not find"))) {
                return true;
            }
            Throwable cause = current.getCause();
            if (cause == current) {
                break;
            }
            current = cause;
        }
        return false;
    }

    protected boolean isBinaryDataNotFound(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (StringUtils.containsIgnoreCase(current.getMessage(), "not have a binary data stream")) {
                return true;
            }
            if (current instanceof RemoteProcessEngineException remoteException
                    && StringUtils.containsIgnoreCase(
                    remoteException.getResponseMessage(), "not have a binary data stream")) {
                return true;
            }
            Throwable cause = current.getCause();
            if (cause == current) {
                break;
            }
            current = cause;
        }
        return false;
    }
}
