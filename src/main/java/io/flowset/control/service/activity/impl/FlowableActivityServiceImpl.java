/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.activity.impl;

import feign.FeignException;
import feign.utils.ExceptionUtils;
import io.flowset.control.entity.activity.ActivityInstanceTreeItem;
import io.flowset.control.entity.activity.ActivityShortData;
import io.flowset.control.entity.activity.HistoricActivityInstanceData;
import io.flowset.control.entity.activity.ProcessActivityStatistics;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.ActivityFilter;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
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
import io.flowset.control.restsupport.flowable.FlowableQueries;
import io.flowset.control.service.activity.ActivityLoadContext;
import io.flowset.control.service.activity.ActivityService;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineServiceDelegate;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.jmix.core.Sort;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static io.flowset.control.util.ExceptionUtils.isConnectionError;

/**
 * Read-only Flowable activity adapter. History reads use the historic activity instance query endpoint, runtime
 * activity and statistics reads use the runtime activity instance query endpoint.
 */
@EngineServiceDelegate
@Service("control_FlowableActivityService")
@Slf4j
public class FlowableActivityServiceImpl implements ActivityService {

    protected static final int UNPAGED_PAGE_SIZE = 500;
    protected static final String SEQUENCE_FLOW_TYPE = "sequenceFlow";
    protected static final String SEQUENCE_FLOW_ID_PREFIX = "_flow_";
    protected static final Map<String, String> HISTORY_SORT_PROPERTIES = Map.ofEntries(
            Map.entry("activityInstanceId", "activityInstanceId"),
            Map.entry("id", "activityInstanceId"),
            Map.entry("activityId", "activityId"),
            Map.entry("activityType", "activityType"),
            Map.entry("activityName", "activityName"),
            Map.entry("startTime", "startTime"),
            Map.entry("endTime", "endTime"),
            Map.entry("durationInMillis", "duration"),
            Map.entry("executionId", "executionId"),
            Map.entry("processInstanceId", "processInstanceId"),
            Map.entry("processDefinitionId", "processDefinitionId"),
            Map.entry("tenantId", "tenantId"));

    protected final EngineService engineService;
    protected final FeignClientProvider feignClientProvider;
    protected final EngineAuthenticator engineAuthenticator;
    protected final FlowableFeignErrorDecoder errorDecoder;
    protected final EngineTenantProvider engineTenantProvider;
    protected final FlowableActivityMapper activityMapper;

    public FlowableActivityServiceImpl(EngineService engineService,
                                       FeignClientProvider feignClientProvider,
                                       EngineAuthenticator engineAuthenticator,
                                       FlowableFeignErrorDecoder errorDecoder,
                                       EngineTenantProvider engineTenantProvider,
                                       FlowableActivityMapper activityMapper) {
        this.engineService = engineService;
        this.feignClientProvider = feignClientProvider;
        this.engineAuthenticator = engineAuthenticator;
        this.errorDecoder = errorDecoder;
        this.engineTenantProvider = engineTenantProvider;
        this.activityMapper = activityMapper;
    }

    @Override
    public List<ActivityShortData> findRunningActivities(String processInstanceId) {
        try {
            FlowableProcessApiClient client = createClient();
            FlowableHistoricActivityInstanceQueryRequest request = createProcessInstanceQuery(processInstanceId);
            request.setFinished(false);
            List<FlowableHistoricActivityInstance> rows = loadAllHistoricPages(client, request, null);
            return mapShortActivities(rows);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load running activities because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load running activities because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            if (isNotFound(e)) {
                log.error("Unable to load running activities because they were not found: {}", e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public List<ActivityShortData> findFinishedActivities(String processInstanceId) {
        try {
            FlowableProcessApiClient client = createClient();
            FlowableHistoricActivityInstanceQueryRequest request = createProcessInstanceQuery(processInstanceId);
            request.setFinished(true);
            List<FlowableHistoricActivityInstance> rows = loadAllHistoricPages(client, request, null);
            return mapShortActivities(rows);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load finished activities because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load finished activities because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            if (isNotFound(e)) {
                log.error("Unable to load finished activities because they were not found: {}", e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public List<ActivityInstanceTreeItem> getActivityInstancesTree(String processInstanceId) {
        if (StringUtils.isBlank(processInstanceId)) {
            return List.of();
        }
        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();

            FlowableActivityInstanceQueryRequest activityRequest = new FlowableActivityInstanceQueryRequest();
            activityRequest.setProcessInstanceId(processInstanceId);
            activityRequest.setFinished(false);
            applyTenant(activityRequest, tenantId);

            List<FlowableHistoricActivityInstance> activities = loadAllActivityPages(client, activityRequest);
            if (activities == null || activities.isEmpty()) {
                return List.of();
            }

            FlowableExecutionQueryRequest executionRequest = new FlowableExecutionQueryRequest();
            executionRequest.setProcessInstanceId(processInstanceId);
            applyTenant(executionRequest, tenantId);

            List<FlowableExecution> executions = loadAllExecutionPages(client, executionRequest);
            if (executions == null) {
                return List.of();
            }

            Map<String, String> parentByExecutionId = new LinkedHashMap<>();
            for (FlowableExecution execution : executions) {
                if (execution != null && StringUtils.isNotBlank(execution.getId())) {
                    parentByExecutionId.put(execution.getId(), textFilter(execution.getParentId()));
                }
            }

            String rowDefinitionId = firstProcessDefinitionId(activities);
            FlowableHistoricProcessInstance historicProcessInstance =
                    loadHistoricProcessInstance(client, processInstanceId);
            String rootLabel = resolveRootLabel(historicProcessInstance, rowDefinitionId);
            ActivityInstanceTreeItem root = activityMapper.createRootTreeItem(processInstanceId, rootLabel);

            List<ActivityInstanceTreeItem> activityItems = new ArrayList<>();
            Map<ActivityInstanceTreeItem, String> executionByItem = new IdentityHashMap<>();
            Map<String, ActivityInstanceTreeItem> itemByExecutionId = new LinkedHashMap<>();
            for (FlowableHistoricActivityInstance row : activities) {
                if (row == null) {
                    continue;
                }
                ActivityInstanceTreeItem item = activityMapper.toTreeItem(row);
                if (item == null) {
                    continue;
                }
                String executionId = textFilter(row.getExecutionId());
                if (executionId == null) {
                    executionId = firstExecutionId(item);
                }
                activityItems.add(item);
                executionByItem.put(item, executionId);
                if (executionId != null) {
                    itemByExecutionId.putIfAbsent(executionId, item);
                }
            }
            if (activityItems.isEmpty()) {
                return List.of();
            }

            for (ActivityInstanceTreeItem item : activityItems) {
                String executionId = executionByItem.get(item);
                ActivityInstanceTreeItem parent = resolveParent(item, executionId, root,
                        parentByExecutionId, itemByExecutionId);
                item.setParentActivityInstance(parent);
            }
            breakParentCycles(activityItems, root);

            Map<ActivityInstanceTreeItem, List<ActivityInstanceTreeItem>> children = new IdentityHashMap<>();
            for (ActivityInstanceTreeItem item : activityItems) {
                children.computeIfAbsent(item.getParentActivityInstance(), key -> new ArrayList<>()).add(item);
            }

            List<ActivityInstanceTreeItem> result = new ArrayList<>();
            result.add(root);
            appendChildren(root, children, result);
            return result;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load activity instances tree because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load activity instances tree because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            if (isNotFound(e)) {
                log.warn("Unable to load activity instances tree because process instance was not found: {}",
                        e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public List<HistoricActivityInstanceData> findAllHistoryActivities(ActivityLoadContext loadContext) {
        try {
            ActivityFilter filter = loadContext != null ? loadContext.getFilter() : null;
            Sort sort = loadContext != null ? loadContext.getSort() : null;
            Integer firstResult = loadContext != null ? loadContext.getFirstResult() : null;
            Integer maxResults = loadContext != null ? loadContext.getMaxResults() : null;
            if (firstResult != null && maxResults != null) {
                FlowableQueries.list(firstResult, maxResults);
            }

            FlowableProcessApiClient client = createClient();
            FlowableHistoricActivityInstanceQueryRequest request = createActivityQuery(filter);
            List<FlowableHistoricActivityInstance> rows = loadAllHistoricPages(client, request, sort);
            List<FlowableHistoricActivityInstance> pageRows = applyPaging(rows, firstResult, maxResults);
            return mapHistoricActivities(pageRows);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load historic activities because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic activities because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            if (isNotFound(e)) {
                log.error("Unable to load historic activities because they were not found: {}", e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public long getHistoryActivitiesCount(@Nullable ActivityFilter filter) {
        try {
            FlowableProcessApiClient client = createClient();
            FlowableHistoricActivityInstanceQueryRequest request = createActivityQuery(filter);
            List<FlowableHistoricActivityInstance> rows = loadAllHistoricPages(client, request, null);
            return rows != null ? rows.size() : 0;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load historic activities count because BPM engine not selected");
                return 0;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic activities count because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            if (isNotFound(e)) {
                log.error("Unable to load historic activities count because they were not found: {}", e.getMessage());
                return 0;
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public HistoricActivityInstanceData findById(String activityInstanceId) {
        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();
            FlowableHistoricActivityInstanceQueryRequest request = new FlowableHistoricActivityInstanceQueryRequest();
            request.setActivityInstanceId(activityInstanceId);
            applyTenant(request, tenantId);

            FlowableDataResponse<FlowableHistoricActivityInstance> response =
                    loadHistoricPage(client, request, FlowableQueries.list(0, 1));
            if (response == null) {
                return null;
            }
            for (FlowableHistoricActivityInstance row : response.getData()) {
                if (row == null || !Objects.equals(row.getId(), activityInstanceId)) {
                    continue;
                }
                if (isSequenceFlow(row)) {
                    log.warn("Historic activity '{}' is a sequence flow and is not returned", activityInstanceId);
                    return null;
                }
                if (tenantId != null && !tenantsEqual(tenantId, row.getTenantId())) {
                    log.warn("Historic activity '{}' belongs to another tenant", activityInstanceId);
                    return null;
                }
                return activityMapper.toHistoricActivityData(row);
            }
            return null;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load historic activity by id '{}' because BPM engine not selected",
                        activityInstanceId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic activity by id '{}' because of connection error: {}",
                        activityInstanceId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            if (isNotFound(e)) {
                log.warn("Historic activity by id '{}' not found: {}", activityInstanceId, e.getMessage());
                return null;
            }
            throw e;
        }
    }

    @Override
    public List<ProcessActivityStatistics> getStatisticsByProcessId(String processDefinitionId) {
        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();
            FlowableActivityInstanceQueryRequest request = new FlowableActivityInstanceQueryRequest();
            request.setProcessDefinitionId(processDefinitionId);
            request.setFinished(false);
            applyTenant(request, tenantId);

            List<FlowableHistoricActivityInstance> rows = loadAllActivityPages(client, request);
            if (rows == null) {
                return List.of();
            }
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (FlowableHistoricActivityInstance row : rows) {
                if (row == null || isSequenceFlow(row) || StringUtils.isBlank(row.getActivityId())) {
                    continue;
                }
                counts.merge(row.getActivityId(), 1, Integer::sum);
            }
            List<ProcessActivityStatistics> statistics = new ArrayList<>();
            counts.forEach((activityId, count) ->
                    statistics.add(activityMapper.createStatistics(activityId, count)));
            return statistics;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load process definition activity statistics by id '{}' because BPM engine not selected",
                        processDefinitionId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load process definition activity statistics by id '{}' because of connection error: {}",
                        processDefinitionId, e.getMessage());
                return null;
            }
            if (isNotFound(e)) {
                log.warn("Unable to load process definition activity statistics by id '{}' because process does not exist",
                        processDefinitionId);
                return null;
            }
            throw e;
        }
    }

    protected ActivityInstanceTreeItem resolveParent(ActivityInstanceTreeItem item,
                                                     @Nullable String executionId,
                                                     ActivityInstanceTreeItem root,
                                                     Map<String, String> parentByExecutionId,
                                                     Map<String, ActivityInstanceTreeItem> itemByExecutionId) {
        if (executionId == null) {
            return root;
        }
        Set<String> visited = new HashSet<>();
        visited.add(executionId);
        String ancestorExecutionId = parentByExecutionId.get(executionId);
        while (ancestorExecutionId != null) {
            if (!visited.add(ancestorExecutionId)) {
                return root;
            }
            ActivityInstanceTreeItem candidate = itemByExecutionId.get(ancestorExecutionId);
            if (candidate != null && candidate != item) {
                return candidate;
            }
            ancestorExecutionId = parentByExecutionId.get(ancestorExecutionId);
        }
        return root;
    }

    protected void breakParentCycles(List<ActivityInstanceTreeItem> items, ActivityInstanceTreeItem root) {
        for (ActivityInstanceTreeItem item : items) {
            Set<ActivityInstanceTreeItem> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            ActivityInstanceTreeItem current = item;
            while (current != null) {
                if (!visited.add(current)) {
                    item.setParentActivityInstance(root);
                    break;
                }
                current = current.getParentActivityInstance();
            }
        }
    }

    protected void appendChildren(ActivityInstanceTreeItem parent,
                                  Map<ActivityInstanceTreeItem, List<ActivityInstanceTreeItem>> children,
                                  List<ActivityInstanceTreeItem> result) {
        List<ActivityInstanceTreeItem> parentChildren = children.get(parent);
        if (parentChildren == null) {
            return;
        }
        for (ActivityInstanceTreeItem child : parentChildren) {
            result.add(child);
            appendChildren(child, children, result);
        }
    }

    @Nullable
    protected String firstExecutionId(@Nullable ActivityInstanceTreeItem item) {
        if (item == null || item.getExecutionIds() == null || item.getExecutionIds().isEmpty()) {
            return null;
        }
        return textFilter(item.getExecutionIds().getFirst());
    }

    @Nullable
    protected String firstProcessDefinitionId(List<FlowableHistoricActivityInstance> rows) {
        for (FlowableHistoricActivityInstance row : rows) {
            if (row != null && StringUtils.isNotBlank(row.getProcessDefinitionId())) {
                return row.getProcessDefinitionId();
            }
        }
        return null;
    }

    @Nullable
    protected FlowableHistoricProcessInstance loadHistoricProcessInstance(FlowableProcessApiClient client,
                                                                         String processInstanceId) {
        try {
            ResponseEntity<FlowableHistoricProcessInstance> response =
                    client.getHistoricProcessInstance(processInstanceId);
            if (response == null || response.getStatusCode() == null
                    || !response.getStatusCode().is2xxSuccessful()) {
                log.warn("Unable to load historic process instance '{}' for activity tree root label, status code: {}",
                        processInstanceId, response != null ? response.getStatusCode() : null);
                return null;
            }
            return response.getBody();
        } catch (Exception e) {
            log.warn("Unable to load historic process instance '{}' for activity tree root label: {}",
                    processInstanceId, e.getMessage());
            return null;
        }
    }

    @Nullable
    protected String resolveRootLabel(@Nullable FlowableHistoricProcessInstance historicProcessInstance,
                                      @Nullable String fallbackProcessDefinitionId) {
        if (historicProcessInstance != null) {
            if (StringUtils.isNotBlank(historicProcessInstance.getName())) {
                return historicProcessInstance.getName();
            }
            if (StringUtils.isNotBlank(historicProcessInstance.getBusinessKey())) {
                return historicProcessInstance.getBusinessKey();
            }
            if (StringUtils.isNotBlank(historicProcessInstance.getProcessDefinitionName())) {
                return historicProcessInstance.getProcessDefinitionName();
            }
            String processDefinitionId = StringUtils.isNotBlank(historicProcessInstance.getProcessDefinitionId())
                    ? historicProcessInstance.getProcessDefinitionId()
                    : fallbackProcessDefinitionId;
            String definitionKey = definitionKeyFromId(processDefinitionId);
            if (definitionKey != null) {
                return definitionKey;
            }
            if (StringUtils.isNotBlank(processDefinitionId)) {
                return processDefinitionId;
            }
        }
        return StringUtils.isNotBlank(fallbackProcessDefinitionId) ? fallbackProcessDefinitionId : null;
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

    protected FlowableHistoricActivityInstanceQueryRequest createProcessInstanceQuery(String processInstanceId) {
        FlowableHistoricActivityInstanceQueryRequest request = new FlowableHistoricActivityInstanceQueryRequest();
        request.setProcessInstanceId(processInstanceId);
        applyTenant(request, engineTenantProvider.getCurrentUserTenantId());
        return request;
    }

    protected FlowableHistoricActivityInstanceQueryRequest createActivityQuery(@Nullable ActivityFilter filter) {
        FlowableHistoricActivityInstanceQueryRequest request = new FlowableHistoricActivityInstanceQueryRequest();
        if (filter != null) {
            request.setProcessInstanceId(textFilter(filter.getProcessInstanceId()));
        }
        applyTenant(request, engineTenantProvider.getCurrentUserTenantId());
        return request;
    }

    protected void applyTenant(FlowableHistoricActivityInstanceQueryRequest request, @Nullable String tenantId) {
        if (tenantId != null) {
            request.setTenantId(tenantId);
        }
    }

    protected void applyTenant(FlowableActivityInstanceQueryRequest request, @Nullable String tenantId) {
        if (tenantId != null) {
            request.setTenantId(tenantId);
        }
    }

    protected void applyTenant(FlowableExecutionQueryRequest request, @Nullable String tenantId) {
        if (tenantId != null) {
            request.setTenantId(tenantId);
        }
    }

    @Nullable
    protected FlowableDataResponse<FlowableHistoricActivityInstance> loadHistoricPage(
            FlowableProcessApiClient client,
            FlowableHistoricActivityInstanceQueryRequest request,
            FlowableQueries.FlowableListQuery page) {
        ResponseEntity<FlowableDataResponse<FlowableHistoricActivityInstance>> response =
                client.queryHistoricActivityInstances(request, page.start(), page.size(),
                        page.sort(), page.order());
        if (response == null || response.getStatusCode() == null || !response.getStatusCode().is2xxSuccessful()) {
            log.error("Error on historic activities loading, query: {}, status code: {}", request,
                    response != null ? response.getStatusCode() : null);
            return null;
        }
        FlowableDataResponse<FlowableHistoricActivityInstance> body = response.getBody();
        if (body == null) {
            log.error("Error on historic activities loading, query: {}: response body is empty", request);
            return null;
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    @Nullable
    protected FlowableDataResponse<FlowableHistoricActivityInstance> loadActivityPage(
            FlowableProcessApiClient client,
            FlowableActivityInstanceQueryRequest request,
            FlowableQueries.FlowableListQuery page) {
        ResponseEntity<FlowableDataResponse<FlowableHistoricActivityInstance>> response =
                client.queryActivityInstances(request, page.start(), page.size(), page.sort(), page.order());
        if (response == null || response.getStatusCode() == null || !response.getStatusCode().is2xxSuccessful()) {
            log.error("Error on runtime activities loading, query: {}, status code: {}", request,
                    response != null ? response.getStatusCode() : null);
            return null;
        }
        FlowableDataResponse<FlowableHistoricActivityInstance> body = response.getBody();
        if (body == null) {
            log.error("Error on runtime activities loading, query: {}: response body is empty", request);
            return null;
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    @Nullable
    protected FlowableDataResponse<FlowableExecution> loadExecutionPage(
            FlowableProcessApiClient client,
            FlowableExecutionQueryRequest request,
            FlowableQueries.FlowableListQuery page) {
        ResponseEntity<FlowableDataResponse<FlowableExecution>> response =
                client.queryExecutions(request, page.start(), page.size(), page.sort(), page.order());
        if (response == null || response.getStatusCode() == null || !response.getStatusCode().is2xxSuccessful()) {
            log.error("Error on executions loading, query: {}, status code: {}", request,
                    response != null ? response.getStatusCode() : null);
            return null;
        }
        FlowableDataResponse<FlowableExecution> body = response.getBody();
        if (body == null) {
            log.error("Error on executions loading, query: {}: response body is empty", request);
            return null;
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    @Nullable
    protected List<FlowableExecution> loadAllExecutionPages(
            FlowableProcessApiClient client,
            FlowableExecutionQueryRequest request) {
        List<FlowableExecution> result = new ArrayList<>();
        int start = 0;
        long scanned = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(start, UNPAGED_PAGE_SIZE);
            FlowableDataResponse<FlowableExecution> response = loadExecutionPage(client, request, page);
            if (response == null) {
                return null;
            }
            List<FlowableExecution> data = response.getData();
            for (FlowableExecution row : data) {
                if (row != null) {
                    result.add(row);
                }
            }
            scanned += data.size();
            if (data.isEmpty() || scanned >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    @Nullable
    protected List<FlowableHistoricActivityInstance> loadAllHistoricPages(
            FlowableProcessApiClient client,
            FlowableHistoricActivityInstanceQueryRequest request,
            @Nullable Sort sort) {
        List<FlowableHistoricActivityInstance> result = new ArrayList<>();
        int start = 0;
        long scanned = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                    start, UNPAGED_PAGE_SIZE, sort, HISTORY_SORT_PROPERTIES);
            FlowableDataResponse<FlowableHistoricActivityInstance> response =
                    loadHistoricPage(client, request, page);
            if (response == null) {
                return null;
            }
            List<FlowableHistoricActivityInstance> data = response.getData();
            for (FlowableHistoricActivityInstance row : data) {
                if (row != null && !isSequenceFlow(row)) {
                    result.add(row);
                }
            }
            scanned += data.size();
            if (data.isEmpty() || scanned >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    @Nullable
    protected List<FlowableHistoricActivityInstance> loadAllActivityPages(
            FlowableProcessApiClient client,
            FlowableActivityInstanceQueryRequest request) {
        List<FlowableHistoricActivityInstance> result = new ArrayList<>();
        int start = 0;
        long scanned = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(start, UNPAGED_PAGE_SIZE);
            FlowableDataResponse<FlowableHistoricActivityInstance> response =
                    loadActivityPage(client, request, page);
            if (response == null) {
                return null;
            }
            List<FlowableHistoricActivityInstance> data = response.getData();
            for (FlowableHistoricActivityInstance row : data) {
                if (row != null && !isSequenceFlow(row)) {
                    result.add(row);
                }
            }
            scanned += data.size();
            if (data.isEmpty() || scanned >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected List<FlowableHistoricActivityInstance> applyPaging(
            @Nullable List<FlowableHistoricActivityInstance> rows,
            @Nullable Integer firstResult,
            @Nullable Integer maxResults) {
        if (rows == null) {
            return List.of();
        }
        if (firstResult == null || maxResults == null) {
            return rows;
        }
        int fromIndex = Math.min(firstResult, rows.size());
        long requestedEnd = (long) firstResult + maxResults;
        int toIndex = (int) Math.min(requestedEnd, rows.size());
        return rows.subList(fromIndex, toIndex);
    }

    protected List<ActivityShortData> mapShortActivities(
            @Nullable List<FlowableHistoricActivityInstance> rows) {
        if (rows == null) {
            return List.of();
        }
        return rows.stream()
                .filter(Objects::nonNull)
                .map(activityMapper::toActivityShortData)
                .filter(Objects::nonNull)
                .toList();
    }

    protected List<HistoricActivityInstanceData> mapHistoricActivities(
            @Nullable List<FlowableHistoricActivityInstance> rows) {
        if (rows == null) {
            return List.of();
        }
        return rows.stream()
                .filter(Objects::nonNull)
                .map(activityMapper::toHistoricActivityData)
                .filter(Objects::nonNull)
                .toList();
    }

    protected boolean isSequenceFlow(FlowableHistoricActivityInstance row) {
        if (SEQUENCE_FLOW_TYPE.equals(row.getActivityType())) {
            return true;
        }
        return StringUtils.isBlank(row.getActivityType())
                && row.getActivityId() != null
                && row.getActivityId().startsWith(SEQUENCE_FLOW_ID_PREFIX);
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
}
