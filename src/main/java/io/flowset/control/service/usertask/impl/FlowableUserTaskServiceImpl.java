/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.usertask.impl;

import feign.FeignException;
import feign.utils.ExceptionUtils;
import io.flowset.control.entity.UserTaskData;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.UserTaskFilter;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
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
import io.flowset.control.restsupport.flowable.FlowableQueries;
import io.flowset.control.restsupport.flowable.FlowableRestVariable;
import io.flowset.control.restsupport.flowable.FlowableTask;
import io.flowset.control.restsupport.flowable.FlowableTaskActionRequest;
import io.flowset.control.restsupport.flowable.FlowableTaskQueryRequest;
import io.flowset.control.restsupport.flowable.FlowableTaskUpdateRequest;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.variable.FlowableVariableUtils;
import io.flowset.control.service.engine.EngineServiceDelegate;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.usertask.UserTaskLoadContext;
import io.flowset.control.service.usertask.UserTaskService;
import io.jmix.core.Sort;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static io.flowset.control.util.ExceptionUtils.isConnectionError;

/**
 * Flowable user task adapter. Runtime reads use the task query endpoint; assignee updates use
 * {@code PUT /runtime/tasks} and completion uses {@code POST /runtime/tasks} with action {@code complete}.
 */
@EngineServiceDelegate
@Service("control_FlowableUserTaskService")
@Slf4j
public class FlowableUserTaskServiceImpl implements UserTaskService {

    protected static final int UNPAGED_PAGE_SIZE = 500;
    protected static final String ACTION_COMPLETE = "complete";
    protected static final Map<String, String> SORT_PROPERTIES = Map.ofEntries(
            Map.entry("id", "id"),
            Map.entry("taskId", "id"),
            Map.entry("name", "name"),
            Map.entry("description", "description"),
            Map.entry("dueDate", "dueDate"),
            Map.entry("createTime", "createTime"),
            Map.entry("priority", "priority"),
            Map.entry("executionId", "executionId"),
            Map.entry("processInstanceId", "processInstanceId"),
            Map.entry("tenantId", "tenantId"),
            Map.entry("assignee", "assignee"),
            Map.entry("owner", "owner"));
    protected static final Map<String, String> HISTORY_SORT_PROPERTIES = Map.ofEntries(
            Map.entry("id", "taskInstanceId"),
            Map.entry("taskId", "taskInstanceId"),
            Map.entry("name", "name"),
            Map.entry("description", "description"),
            Map.entry("dueDate", "dueDate"),
            Map.entry("createTime", "startTime"),
            Map.entry("startTime", "startTime"),
            Map.entry("endTime", "endTime"),
            Map.entry("priority", "priority"),
            Map.entry("executionId", "executionId"),
            Map.entry("processInstanceId", "processInstanceId"),
            Map.entry("processDefinitionId", "processDefinitionId"),
            Map.entry("tenantId", "tenantId"),
            Map.entry("assignee", "assignee"),
            Map.entry("owner", "owner"),
            Map.entry("taskDefinitionKey", "taskDefinitionKey"),
            Map.entry("duration", "duration"),
            Map.entry("deleteReason", "deleteReason"));

    protected final EngineService engineService;
    protected final FeignClientProvider feignClientProvider;
    protected final EngineAuthenticator engineAuthenticator;
    protected final FlowableFeignErrorDecoder errorDecoder;
    protected final EngineTenantProvider engineTenantProvider;
    protected final FlowableTaskMapper taskMapper;

    public FlowableUserTaskServiceImpl(EngineService engineService,
                                       FeignClientProvider feignClientProvider,
                                       EngineAuthenticator engineAuthenticator,
                                       FlowableFeignErrorDecoder errorDecoder,
                                       EngineTenantProvider engineTenantProvider,
                                       FlowableTaskMapper taskMapper) {
        this.engineService = engineService;
        this.feignClientProvider = feignClientProvider;
        this.engineAuthenticator = engineAuthenticator;
        this.errorDecoder = errorDecoder;
        this.engineTenantProvider = engineTenantProvider;
        this.taskMapper = taskMapper;
    }

    @Override
    public List<UserTaskData> findRuntimeTasks(UserTaskLoadContext loadContext) {
        try {
            UserTaskFilter filter = loadContext.getFilter();
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();
            FlowableTaskQueryRequest request = buildTaskQueryRequest(filter, tenantId);

            if (hasActivityInstanceFilter(filter)) {
                String activityTaskId = findActivityInstanceTaskId(client, filter.getActivityInstanceId());
                if (activityTaskId == null) {
                    return List.of();
                }
                request.setTaskId(activityTaskId);
            }

            List<FlowableTask> tasks;
            if (requiresClientAssignedFiltering(filter)) {
                List<FlowableTask> rows = loadAllTaskPages(client, request, loadContext.getSort());
                if (rows == null) {
                    return List.of();
                }
                List<FlowableTask> assigned = rows.stream()
                        .filter(Objects::nonNull)
                        .filter(task -> task.getAssignee() != null)
                        .toList();
                tasks = applyClientPaging(assigned, loadContext.getFirstResult(), loadContext.getMaxResults());
            } else if (loadContext.getFirstResult() != null && loadContext.getMaxResults() != null) {
                FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                        loadContext.getFirstResult(), loadContext.getMaxResults(), loadContext.getSort(),
                        SORT_PROPERTIES);
                FlowableDataResponse<FlowableTask> response = loadPage(client, request, page);
                if (response == null) {
                    return List.of();
                }
                tasks = response.getData();
            } else {
                List<FlowableTask> rows = loadAllTaskPages(client, request, loadContext.getSort());
                if (rows == null) {
                    return List.of();
                }
                tasks = rows;
            }
            return mapTasks(tasks);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load user tasks because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load user tasks because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public long getRuntimeTasksCount(@Nullable UserTaskFilter filter) {
        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();
            FlowableTaskQueryRequest request = buildTaskQueryRequest(filter, tenantId);

            if (hasActivityInstanceFilter(filter)) {
                String activityTaskId = findActivityInstanceTaskId(client, filter.getActivityInstanceId());
                if (activityTaskId == null) {
                    return 0;
                }
                request.setTaskId(activityTaskId);
            }

            if (requiresClientAssignedFiltering(filter)) {
                List<FlowableTask> rows = loadAllTaskPages(client, request, null);
                if (rows == null) {
                    return 0;
                }
                return rows.stream()
                        .filter(Objects::nonNull)
                        .filter(task -> task.getAssignee() != null)
                        .count();
            }

            FlowableDataResponse<FlowableTask> response = loadPage(client, request, FlowableQueries.list(0, 1));
            return response != null ? response.getTotal() : 0;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load user task count because BPM engine not selected");
                return 0;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load user task count because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public List<UserTaskData> findHistoricTasks(UserTaskLoadContext loadContext) {
        try {
            UserTaskFilter filter = loadContext.getFilter();
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();
            FlowableHistoricTaskQueryRequest request = buildHistoricTaskQueryRequest(filter, tenantId);

            if (hasActivityInstanceFilter(filter)) {
                String activityTaskId = findActivityInstanceTaskId(client, filter.getActivityInstanceId());
                if (activityTaskId == null) {
                    return List.of();
                }
                request.setTaskId(activityTaskId);
            }

            List<FlowableHistoricTaskInstance> tasks;
            if (loadContext.getFirstResult() != null && loadContext.getMaxResults() != null) {
                FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                        loadContext.getFirstResult(), loadContext.getMaxResults(), loadContext.getSort(),
                        HISTORY_SORT_PROPERTIES);
                FlowableDataResponse<FlowableHistoricTaskInstance> response = loadHistoricTaskPage(client, request, page);
                if (response == null) {
                    return List.of();
                }
                tasks = response.getData();
            } else {
                tasks = loadAllHistoricTaskPages(client, request, loadContext.getSort());
                if (tasks == null) {
                    return List.of();
                }
            }
            return mapHistoricTasks(tasks);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load historic user tasks because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic user tasks because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public long getHistoryTasksCount(@Nullable UserTaskFilter filter) {
        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();
            FlowableHistoricTaskQueryRequest request = buildHistoricTaskQueryRequest(filter, tenantId);

            if (hasActivityInstanceFilter(filter)) {
                String activityTaskId = findActivityInstanceTaskId(client, filter.getActivityInstanceId());
                if (activityTaskId == null) {
                    return 0;
                }
                request.setTaskId(activityTaskId);
            }

            FlowableDataResponse<FlowableHistoricTaskInstance> response = loadHistoricTaskPage(
                    client, request, FlowableQueries.list(0, 1));
            return response != null ? response.getTotal() : 0;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load historic user task count because BPM engine not selected");
                return 0;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic user task count because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public void setAssignee(String taskId, String newAssignee) {
        try {
            FlowableTaskUpdateRequest request = new FlowableTaskUpdateRequest();
            request.setAssignee(StringUtils.isBlank(newAssignee) ? null : newAssignee);
            FlowableProcessApiClient client = createClient();
            ResponseEntity<FlowableTask> response = client.updateTask(taskId, request);
            if (response == null || response.getStatusCode() == null || !response.getStatusCode().is2xxSuccessful()) {
                throw new IllegalStateException("Unable to update assignee for user task '" + taskId
                        + "' because the engine returned status "
                        + (response != null ? response.getStatusCode() : null));
            }
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (isConnectionError(rootCause)) {
                log.error("Unable reassign user task by id '{}' because of connection error: {}", taskId,
                        e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public void completeTaskById(String taskId, Collection<VariableInstanceData> variableInstances) {
        try {
            FlowableTaskActionRequest request = new FlowableTaskActionRequest();
            request.setAction(ACTION_COMPLETE);
            List<FlowableRestVariable> variables = FlowableVariableUtils.createRestVariables(variableInstances);
            if (!variables.isEmpty()) {
                request.setVariables(variables);
            }
            FlowableProcessApiClient client = createClient();
            ResponseEntity<Void> response = client.executeTaskAction(taskId, request);
            if (response == null || response.getStatusCode() == null || !response.getStatusCode().is2xxSuccessful()) {
                throw new IllegalStateException("Unable to complete user task '" + taskId
                        + "' because the engine returned status "
                        + (response != null ? response.getStatusCode() : null));
            }
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (isConnectionError(rootCause)) {
                log.error("Unable complete user task by id '{}' because of connection error: {}", taskId,
                        e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public UserTaskData findTaskById(String taskId) {
        try {
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableProcessApiClient client = createClient();
            ResponseEntity<FlowableHistoricTaskInstance> response =
                    client.getHistoricTaskInstance(taskId);
            if (response == null || response.getStatusCode() == null
                    || !response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                log.warn("Unable to load historic user task by id '{}' because it was not returned", taskId);
                return null;
            }

            FlowableHistoricTaskInstance row = response.getBody();
            if (tenantId != null && !tenantsEqual(tenantId, row.getTenantId())) {
                log.warn("Historic user task by id '{}' belongs to another tenant", taskId);
                return null;
            }

            UserTaskData data = taskMapper.toHistoricTaskData(row);
            if (data != null && row.getEndTime() == null) {
                loadRuntimeSuspendedFlag(client, taskId, data);
            }
            return data;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load historic user task by id '{}' because BPM engine not selected", taskId);
                return null;
            }
            if (isNotFound(e)) {
                log.warn("Historic user task by id '{}' not found: {}", taskId, e.getMessage());
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic user task by id '{}' because of connection error: {}",
                        taskId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    protected void loadRuntimeSuspendedFlag(FlowableProcessApiClient client, String taskId, UserTaskData data) {
        try {
            ResponseEntity<FlowableTask> response = client.getTask(taskId);
            if (response == null || response.getStatusCode() == null
                    || !response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                return;
            }
            FlowableTask runtimeTask = response.getBody();
            data.setSuspended(Boolean.TRUE.equals(runtimeTask.getSuspended()));
        } catch (RuntimeException e) {
            if (!isNotFound(e)) {
                throw e;
            }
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

    protected FlowableTaskQueryRequest buildTaskQueryRequest(@Nullable UserTaskFilter filter,
                                                             @Nullable String tenantId) {
        FlowableTaskQueryRequest request = new FlowableTaskQueryRequest();
        if (filter != null) {
            request.setProcessInstanceId(textFilter(filter.getProcessInstanceId()));
            request.setProcessDefinitionKey(textFilter(filter.getProcessDefinitionKey()));
            request.setTaskDefinitionKeyLike(likeFilter(filter.getTaskKeyLike()));
            request.setNameLike(likeFilter(filter.getTaskNameLike()));
            request.setAssigneeLike(likeFilter(filter.getAssigneeLike()));
            request.setUnassigned(unassignedFilter(filter));
            request.setActive(activeFilter(filter));
            request.setCreatedAfter(toIsoDate(filter.getCreatedAfter()));
            request.setCreatedBefore(toIsoDate(filter.getCreatedBefore()));
        }
        applyTenant(request, tenantId);
        return request;
    }

    @Nullable
    protected Boolean unassignedFilter(@Nullable UserTaskFilter filter) {
        if (filter == null || Boolean.TRUE.equals(filter.getAssigned())) {
            return null;
        }
        if (Boolean.FALSE.equals(filter.getAssigned())) {
            return Boolean.TRUE;
        }
        return Boolean.TRUE.equals(filter.getUnassigned()) ? Boolean.TRUE : null;
    }

    @Nullable
    protected Boolean activeFilter(@Nullable UserTaskFilter filter) {
        if (filter == null) {
            return null;
        }
        if (Boolean.TRUE.equals(filter.getSuspended())) {
            return Boolean.FALSE;
        }
        return filter.getActive();
    }

    protected boolean requiresClientAssignedFiltering(@Nullable UserTaskFilter filter) {
        return filter != null
                && Boolean.TRUE.equals(filter.getAssigned())
                && StringUtils.isBlank(filter.getAssigneeLike());
    }

    protected boolean hasActivityInstanceFilter(@Nullable UserTaskFilter filter) {
        return filter != null && StringUtils.isNotBlank(filter.getActivityInstanceId());
    }

    @Nullable
    protected String findActivityInstanceTaskId(FlowableProcessApiClient client, String activityInstanceId) {
        try {
            ResponseEntity<FlowableDataResponse<FlowableHistoricActivityInstance>> response =
                    client.queryHistoricActivityInstances(
                            Map.of("activityInstanceId", activityInstanceId), 0, 1);
            if (response == null || response.getStatusCode() == null
                    || !response.getStatusCode().is2xxSuccessful()) {
                return null;
            }
            FlowableDataResponse<FlowableHistoricActivityInstance> body = response.getBody();
            if (body == null || body.getData() == null) {
                return null;
            }
            for (FlowableHistoricActivityInstance instance : body.getData()) {
                if (instance != null && StringUtils.isNotBlank(instance.getTaskId())) {
                    return instance.getTaskId();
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

    protected FlowableHistoricTaskQueryRequest buildHistoricTaskQueryRequest(
            @Nullable UserTaskFilter filter, @Nullable String tenantId) {
        FlowableHistoricTaskQueryRequest request = new FlowableHistoricTaskQueryRequest();
        if (filter != null) {
            request.setProcessInstanceId(textFilter(filter.getProcessInstanceId()));
            request.setProcessDefinitionKey(textFilter(filter.getProcessDefinitionKey()));
            request.setTaskDefinitionKeyLike(likeFilter(filter.getTaskKeyLike()));
            request.setTaskNameLike(likeFilter(filter.getTaskNameLike()));
            request.setTaskAssigneeLike(likeFilter(filter.getAssigneeLike()));
            request.setTaskCreatedAfter(toIsoDate(filter.getCreatedAfter()));
            request.setTaskCreatedBefore(toIsoDate(filter.getCreatedBefore()));
        }
        applyHistoricTenant(request, tenantId);
        return request;
    }

    @Nullable
    protected FlowableDataResponse<FlowableHistoricTaskInstance> loadHistoricTaskPage(
            FlowableProcessApiClient client,
            FlowableHistoricTaskQueryRequest request,
            FlowableQueries.FlowableListQuery page) {
        ResponseEntity<FlowableDataResponse<FlowableHistoricTaskInstance>> response =
                client.queryHistoricTaskInstances(request, page.start(), page.size(), page.sort(), page.order());
        if (response == null || response.getStatusCode() == null || !response.getStatusCode().is2xxSuccessful()) {
            log.error("Error on historic user tasks loading, query: {}, status code: {}", request,
                    response != null ? response.getStatusCode() : null);
            return null;
        }
        FlowableDataResponse<FlowableHistoricTaskInstance> body = response.getBody();
        if (body == null) {
            log.error("Error on historic user tasks loading, query: {}: response body is empty", request);
            return null;
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    @Nullable
    protected List<FlowableHistoricTaskInstance> loadAllHistoricTaskPages(
            FlowableProcessApiClient client,
            FlowableHistoricTaskQueryRequest request,
            @Nullable Sort sort) {
        List<FlowableHistoricTaskInstance> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                    start, UNPAGED_PAGE_SIZE, sort, HISTORY_SORT_PROPERTIES);
            FlowableDataResponse<FlowableHistoricTaskInstance> response = loadHistoricTaskPage(client, request, page);
            if (response == null) {
                return null;
            }
            List<FlowableHistoricTaskInstance> data = response.getData();
            result.addAll(data);

            if (data.isEmpty() || result.size() >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected List<UserTaskData> mapHistoricTasks(@Nullable Collection<FlowableHistoricTaskInstance> tasks) {
        if (tasks == null) {
            return List.of();
        }
        return tasks.stream()
                .filter(Objects::nonNull)
                .map(taskMapper::toHistoricTaskData)
                .filter(Objects::nonNull)
                .toList();
    }

    protected void applyHistoricTenant(FlowableHistoricTaskQueryRequest request, @Nullable String tenantId) {
        if (tenantId != null) {
            request.setTenantId(tenantId);
        }
    }

    protected boolean tenantsEqual(@Nullable String first, @Nullable String second) {
        return Objects.equals(first != null ? first : "", second != null ? second : "");
    }

    @Nullable
    protected FlowableDataResponse<FlowableTask> loadPage(FlowableProcessApiClient client,
                                                         FlowableTaskQueryRequest request,
                                                         FlowableQueries.FlowableListQuery page) {
        ResponseEntity<FlowableDataResponse<FlowableTask>> response = client.queryTasks(
                request, page.start(), page.size(), page.sort(), page.order());
        if (response == null || response.getStatusCode() == null || !response.getStatusCode().is2xxSuccessful()) {
            log.error("Error on user tasks loading, query: {}, status code: {}", request,
                    response != null ? response.getStatusCode() : null);
            return null;
        }
        FlowableDataResponse<FlowableTask> body = response.getBody();
        if (body == null) {
            log.error("Error on user tasks loading, query: {}: response body is empty", request);
            return null;
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    @Nullable
    protected List<FlowableTask> loadAllTaskPages(FlowableProcessApiClient client,
                                                  FlowableTaskQueryRequest request,
                                                  @Nullable Sort sort) {
        List<FlowableTask> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                    start, UNPAGED_PAGE_SIZE, sort, SORT_PROPERTIES);
            FlowableDataResponse<FlowableTask> response = loadPage(client, request, page);
            if (response == null) {
                return null;
            }
            List<FlowableTask> data = response.getData();
            result.addAll(data);

            if (data.isEmpty() || result.size() >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected List<FlowableTask> applyClientPaging(List<FlowableTask> rows,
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

    protected List<UserTaskData> mapTasks(@Nullable Collection<FlowableTask> tasks) {
        if (tasks == null) {
            return List.of();
        }
        return tasks.stream()
                .filter(Objects::nonNull)
                .map(taskMapper::toRuntimeTaskData)
                .filter(Objects::nonNull)
                .toList();
    }

    protected void applyTenant(FlowableTaskQueryRequest request, @Nullable String tenantId) {
        if (tenantId != null) {
            request.setTenantId(tenantId);
        }
    }

    @Nullable
    protected String toIsoDate(@Nullable OffsetDateTime value) {
        return value != null ? value.toInstant().toString() : null;
    }

    @Nullable
    protected String textFilter(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? value : null;
    }

    @Nullable
    protected String likeFilter(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? "%" + value + "%" : null;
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
