/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.job.impl;

import feign.FeignException;
import feign.utils.ExceptionUtils;
import io.flowset.control.entity.batch.BatchData;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.JobFilter;
import io.flowset.control.entity.job.JobData;
import io.flowset.control.entity.job.JobDefinitionData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.mapper.FlowableJobMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableJobActionRequest;
import io.flowset.control.restsupport.flowable.FlowableJobResponse;
import io.flowset.control.restsupport.flowable.FlowableManagementApiClient;
import io.flowset.control.restsupport.flowable.FlowableQueries;
import io.flowset.control.restsupport.flowable.FlowableTimerJobActionRequest;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineServiceDelegate;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.job.JobLoadContext;
import io.flowset.control.service.job.JobService;
import io.jmix.core.Sort;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static io.flowset.control.util.ExceptionUtils.isConnectionError;

/**
 * Flowable management jobs adapter. Executable, timer, suspended and deadletter jobs are separate REST collections and
 * are merged in memory for list/count operations. Flowable does not expose Camunda-style job definitions,
 * per-job suspend/activate, or asynchronous batch retry.
 */
@EngineServiceDelegate
@Service("control_FlowableJobService")
@Slf4j
public class FlowableJobServiceImpl implements JobService {

    protected static final int UNPAGED_PAGE_SIZE = 500;
    protected static final String ACTION_EXECUTE = "execute";
    protected static final String ACTION_MOVE = "move";

    protected static final Map<String, String> SORT_PROPERTIES = Map.of(
            "id", "id",
            "jobId", "id",
            "retries", "retries",
            "dueDate", "dueDate",
            "createTime", "createTime",
            "executionId", "executionId",
            "processInstanceId", "processInstanceId",
            "tenantId", "tenantId");

    protected final EngineService engineService;
    protected final FeignClientProvider feignClientProvider;
    protected final EngineAuthenticator engineAuthenticator;
    protected final FlowableFeignErrorDecoder errorDecoder;
    protected final EngineTenantProvider engineTenantProvider;
    protected final FlowableJobMapper jobMapper;

    public FlowableJobServiceImpl(EngineService engineService,
                                  FeignClientProvider feignClientProvider,
                                  EngineAuthenticator engineAuthenticator,
                                  FlowableFeignErrorDecoder errorDecoder,
                                  EngineTenantProvider engineTenantProvider,
                                  FlowableJobMapper jobMapper) {
        this.engineService = engineService;
        this.feignClientProvider = feignClientProvider;
        this.engineAuthenticator = engineAuthenticator;
        this.errorDecoder = errorDecoder;
        this.engineTenantProvider = engineTenantProvider;
        this.jobMapper = jobMapper;
    }

    @Override
    public List<JobData> findAll(JobLoadContext loadContext) {
        try {
            JobFilter filter = loadContext.getFilter();
            if (isUnsupportedFilter(filter)) {
                return List.of();
            }
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableManagementApiClient client = createClient();

            List<JobData> merged = loadMergedJobs(client, filter, tenantId);
            merged = applyActivityFilter(merged, filter);
            merged = applyClientSort(merged, loadContext.getSort());
            return applyClientPaging(merged, loadContext.getFirstResult(), loadContext.getMaxResults());
        } catch (Exception e) {
            return handleLoadFailure(e, "runtime jobs", List.of());
        }
    }

    @Override
    public long getCount(@Nullable JobFilter filter) {
        try {
            if (isUnsupportedFilter(filter)) {
                return 0L;
            }
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableManagementApiClient client = createClient();

            if (StringUtils.isNotBlank(activityId(filter))) {
                return loadMergedJobs(client, filter, tenantId).stream()
                        .filter(job -> matchesActivity(job, activityId(filter)))
                        .count();
            }

            long total = 0L;
            for (FlowableJobBucket bucket : FlowableJobBucket.values()) {
                FlowableDataResponse<FlowableJobResponse> response = loadPage(client, bucket, filter, tenantId,
                        FlowableQueries.list(0, 1, null, SORT_PROPERTIES));
                total += response.getTotal();
            }
            return total;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to get job count because BPM engine not selected");
                return 0L;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to get job count because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public JobData findById(String jobId) {
        try {
            ResolvedJob resolved = resolveJob(createClient(), jobId);
            if (resolved == null) {
                return null;
            }
            return jobMapper.toJobData(resolved.response(), resolved.bucket().isSuspended());
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load runtime job by id {} because BPM engine not selected", jobId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load runtime job by id {} because of connection error: {}", jobId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    @Nullable
    public JobDefinitionData findJobDefinition(String jobDefinitionId) {
        return null;
    }

    @Override
    public void setJobRetries(String jobId, int retries) {
        try {
            FlowableManagementApiClient client = createClient();
            ResolvedJob resolved = resolveJob(client, jobId);
            if (resolved == null) {
                log.warn("Unable to update retries for job '{}' because it does not exist", jobId);
                return;
            }
            switch (resolved.bucket()) {
                case DEADLETTER -> {
                    log.debug("Moving deadletter job '{}' back to executable jobs; Flowable applies the engine "
                            + "default retry count (requested retries {} are not sent to the REST API)", jobId, retries);
                    FlowableJobActionRequest request = new FlowableJobActionRequest();
                    request.setAction(ACTION_MOVE);
                    client.moveDeadletterJob(jobId, request);
                }
                case EXECUTABLE -> {
                    log.debug("Executing executable job '{}' (Flowable has no retry-count setter; requested retries: {})",
                            jobId, retries);
                    FlowableJobActionRequest request = new FlowableJobActionRequest();
                    request.setAction(ACTION_EXECUTE);
                    client.executeExecutableJob(jobId, request);
                }
                case TIMER -> {
                    log.debug("Moving timer job '{}' (requested retries {} are not sent to the REST API)", jobId, retries);
                    FlowableTimerJobActionRequest request = new FlowableTimerJobActionRequest();
                    request.setAction(ACTION_MOVE);
                    client.actOnTimerJob(jobId, request);
                }
                case SUSPENDED -> throw new UnsupportedOperationException(
                        "Flowable does not support changing retries for suspended jobs via the REST API");
                default -> throw new IllegalStateException("Unexpected job bucket: " + resolved.bucket());
            }
        } catch (UnsupportedOperationException e) {
            throw e;
        } catch (Exception e) {
            handleMutationFailure(e, "update retries for job '%s'".formatted(jobId));
        }
    }

    @Override
    @Nullable
    public BatchData setJobRetriesAsync(List<String> jobIds, int retries) {
        if (CollectionUtils.isEmpty(jobIds)) {
            return null;
        }
        try {
            for (String jobId : jobIds) {
                setJobRetries(jobId, retries);
            }
            log.debug("Synchronously retried {} Flowable jobs (no batch API)", jobIds.size());
            return null;
        } catch (UnsupportedOperationException e) {
            throw e;
        } catch (Exception e) {
            handleMutationFailure(e, "update retries for jobs %s".formatted(jobIds));
            return null;
        }
    }

    @Override
    public String getErrorDetails(String jobId) {
        try {
            FlowableManagementApiClient client = createClient();
            ResolvedJob resolved = resolveJob(client, jobId);
            if (resolved == null) {
                return "";
            }
            ResponseEntity<String> response = resolved.bucket().loadStacktrace(client, jobId);
            if (response != null && response.getStatusCode().is2xxSuccessful()) {
                return StringUtils.defaultString(response.getBody());
            }
            return "";
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (isConnectionError(rootCause)) {
                log.error("Unable to load job stacktrace because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public void activateJob(String jobId) {
        throw new UnsupportedOperationException(
                "Flowable does not support per-job activate via the REST API; suspend the process instance instead");
    }

    @Override
    public void suspendJob(String jobId) {
        throw new UnsupportedOperationException(
                "Flowable does not support per-job suspend via the REST API; suspend the process instance instead");
    }

    protected FlowableManagementApiClient createClient() {
        BpmEngine engine = engineService.getSelectedEngine();
        if (engine == null) {
            throw new EngineNotSelectedException("BPM engine not selected");
        }
        FeignClientCreationContext<FlowableManagementApiClient> context =
                new FeignClientCreationContext<>(FlowableManagementApiClient.class)
                        .setUrl(engine.getBaseUrl())
                        .setErrorDecoder(errorDecoder)
                        .setRequestInterceptor(engineAuthenticator.createLockAwareAuthInterceptor(engine));
        return feignClientProvider.createClient(context);
    }

    protected boolean isUnsupportedFilter(@Nullable JobFilter filter) {
        return filter != null && StringUtils.isNotBlank(filter.getJobDefinitionId());
    }

    protected List<JobData> loadMergedJobs(FlowableManagementApiClient client, @Nullable JobFilter filter,
                                           @Nullable String tenantId) {
        Map<String, JobData> byId = new LinkedHashMap<>();
        for (FlowableJobBucket bucket : FlowableJobBucket.values()) {
            for (FlowableJobResponse row : loadAllRows(client, bucket, filter, tenantId)) {
                if (row == null || StringUtils.isBlank(row.getId())) {
                    continue;
                }
                byId.putIfAbsent(row.getId(), jobMapper.toJobData(row, bucket.isSuspended()));
            }
        }
        return new ArrayList<>(byId.values());
    }

    protected List<FlowableJobResponse> loadAllRows(FlowableManagementApiClient client, FlowableJobBucket bucket,
                                                    @Nullable JobFilter filter, @Nullable String tenantId) {
        List<FlowableJobResponse> rows = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableDataResponse<FlowableJobResponse> page = loadPage(client, bucket, filter, tenantId,
                    FlowableQueries.list(start, UNPAGED_PAGE_SIZE, null, SORT_PROPERTIES));
            List<FlowableJobResponse> data = page.getData() != null ? page.getData() : List.of();
            rows.addAll(data);
            if (data.isEmpty() || data.size() < UNPAGED_PAGE_SIZE || rows.size() >= page.getTotal()) {
                break;
            }
            start += UNPAGED_PAGE_SIZE;
        }
        return rows;
    }

    protected FlowableDataResponse<FlowableJobResponse> loadPage(FlowableManagementApiClient client,
                                                                 FlowableJobBucket bucket,
                                                                 @Nullable JobFilter filter,
                                                                 @Nullable String tenantId,
                                                                 FlowableQueries.FlowableListQuery page) {
        String processInstanceId = filter != null ? blankToNull(filter.getProcessInstanceId()) : null;
        ResponseEntity<FlowableDataResponse<FlowableJobResponse>> response = bucket.list(client,
                null,
                processInstanceId,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                tenantId,
                null,
                page.start(),
                page.size(),
                page.sort(),
                page.order());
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

    protected List<JobData> applyActivityFilter(List<JobData> jobs, @Nullable JobFilter filter) {
        String activityId = activityId(filter);
        if (StringUtils.isBlank(activityId)) {
            return jobs;
        }
        return jobs.stream().filter(job -> matchesActivity(job, activityId)).toList();
    }

    protected boolean matchesActivity(JobData job, String activityId) {
        return StringUtils.equals(activityId, job.getFailedActivityId());
    }

    @Nullable
    protected String activityId(@Nullable JobFilter filter) {
        return filter != null ? blankToNull(filter.getActivityId()) : null;
    }

    protected List<JobData> applyClientSort(List<JobData> jobs, @Nullable Sort sort) {
        if (sort == null || sort.getOrders().isEmpty()) {
            return jobs;
        }
        List<JobData> copy = new ArrayList<>(jobs);
        Comparator<JobData> comparator = null;
        for (Sort.Order order : sort.getOrders()) {
            Comparator<JobData> next = comparatorForProperty(order.getProperty());
            if (next == null) {
                continue;
            }
            if (order.getDirection() == Sort.Direction.DESC) {
                next = next.reversed();
            }
            comparator = comparator == null ? next : comparator.thenComparing(next);
        }
        if (comparator != null) {
            copy.sort(comparator);
        }
        return copy;
    }

    @Nullable
    protected Comparator<JobData> comparatorForProperty(String property) {
        return switch (property) {
            case "id", "jobId" -> Comparator.comparing(JobData::getId, Comparator.nullsLast(String::compareTo));
            case "retries" -> Comparator.comparing(JobData::getRetries, Comparator.nullsLast(Integer::compareTo));
            case "dueDate" -> Comparator.comparing(JobData::getDueDate, Comparator.nullsLast(Comparator.naturalOrder()));
            case "createTime" ->
                    Comparator.comparing(JobData::getCreateTime, Comparator.nullsLast(Comparator.naturalOrder()));
            case "priority" -> Comparator.comparing(JobData::getPriority, Comparator.nullsLast(Long::compareTo));
            case "executionId" ->
                    Comparator.comparing(JobData::getExecutionId, Comparator.nullsLast(String::compareTo));
            case "processInstanceId" ->
                    Comparator.comparing(JobData::getProcessInstanceId, Comparator.nullsLast(String::compareTo));
            case "tenantId" -> Comparator.comparing(JobData::getTenantId, Comparator.nullsLast(String::compareTo));
            default -> null;
        };
    }

    protected List<JobData> applyClientPaging(List<JobData> jobs, @Nullable Integer firstResult,
                                              @Nullable Integer maxResults) {
        if (firstResult == null && maxResults == null) {
            return jobs;
        }
        int from = firstResult != null ? Math.max(0, firstResult) : 0;
        if (from >= jobs.size()) {
            return List.of();
        }
        if (maxResults == null) {
            return jobs.subList(from, jobs.size());
        }
        int to = Math.min(jobs.size(), from + Math.max(0, maxResults));
        return jobs.subList(from, to);
    }

    @Nullable
    protected ResolvedJob resolveJob(FlowableManagementApiClient client, String jobId) {
        for (FlowableJobBucket bucket : FlowableJobBucket.values()) {
            try {
                ResponseEntity<FlowableJobResponse> response = bucket.get(client, jobId);
                FlowableJobResponse body = response != null ? response.getBody() : null;
                if (body != null) {
                    return new ResolvedJob(bucket, body);
                }
            } catch (Exception e) {
                if (!isNotFound(e)) {
                    throw e;
                }
            }
        }
        return null;
    }

    protected <T> T handleLoadFailure(Exception e, String operation, T emptyValue) {
        Throwable rootCause = ExceptionUtils.getRootCause(e);
        if (rootCause instanceof EngineNotSelectedException) {
            log.warn("Unable to load {} because BPM engine not selected", operation);
            return emptyValue;
        }
        if (isConnectionError(rootCause)) {
            log.error("Unable to load {} because of connection error: {}", operation, e.getMessage());
            throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
        }
        throwUnchecked(e);
        return emptyValue;
    }

    protected void handleMutationFailure(Exception e, String operation) {
        Throwable rootCause = ExceptionUtils.getRootCause(e);
        if (isConnectionError(rootCause)) {
            log.error("Unable to {} because of connection error: {}", operation, e.getMessage());
            throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
        }
        throwUnchecked(e);
    }

    protected void throwUnchecked(Exception e) {
        if (e instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        throw new RuntimeException(e);
    }

    protected boolean isNotFound(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof FeignException feignException && feignException.status() == 404) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    @Nullable
    protected String blankToNull(@Nullable String value) {
        return StringUtils.isBlank(value) ? null : value;
    }

    protected record ResolvedJob(FlowableJobBucket bucket, FlowableJobResponse response) {
    }

    protected enum FlowableJobBucket {
        EXECUTABLE(false),
        TIMER(false),
        SUSPENDED(true),
        DEADLETTER(false);

        private final boolean suspended;

        FlowableJobBucket(boolean suspended) {
            this.suspended = suspended;
        }

        boolean isSuspended() {
            return suspended;
        }

        ResponseEntity<FlowableDataResponse<FlowableJobResponse>> list(FlowableManagementApiClient client,
                                                                       String id,
                                                                       String processInstanceId,
                                                                       String executionId,
                                                                       String processDefinitionId,
                                                                       Boolean withException,
                                                                       String exceptionMessage,
                                                                       String dueBefore,
                                                                       String dueAfter,
                                                                       Boolean timersOnly,
                                                                       Boolean messagesOnly,
                                                                       String tenantId,
                                                                       Boolean withoutTenantId,
                                                                       Integer start,
                                                                       Integer size,
                                                                       String sort,
                                                                       String order) {
            return switch (this) {
                case EXECUTABLE -> client.listExecutableJobs(id, processInstanceId, executionId, processDefinitionId,
                        withException, exceptionMessage, dueBefore, dueAfter, timersOnly, messagesOnly, tenantId,
                        withoutTenantId, start, size, sort, order);
                case TIMER -> client.listTimerJobs(id, processInstanceId, executionId, processDefinitionId,
                        withException, exceptionMessage, dueBefore, dueAfter, timersOnly, messagesOnly, tenantId,
                        withoutTenantId, start, size, sort, order);
                case SUSPENDED -> client.listSuspendedJobs(id, processInstanceId, executionId, processDefinitionId,
                        withException, exceptionMessage, dueBefore, dueAfter, timersOnly, messagesOnly, tenantId,
                        withoutTenantId, start, size, sort, order);
                case DEADLETTER -> client.listDeadletterJobs(id, processInstanceId, executionId, processDefinitionId,
                        withException, exceptionMessage, dueBefore, dueAfter, timersOnly, messagesOnly, tenantId,
                        withoutTenantId, start, size, sort, order);
            };
        }

        ResponseEntity<FlowableJobResponse> get(FlowableManagementApiClient client, String jobId) {
            return switch (this) {
                case EXECUTABLE -> client.getExecutableJob(jobId);
                case TIMER -> client.getTimerJob(jobId);
                case SUSPENDED -> client.getSuspendedJob(jobId);
                case DEADLETTER -> client.getDeadletterJob(jobId);
            };
        }

        ResponseEntity<String> loadStacktrace(FlowableManagementApiClient client, String jobId) {
            return switch (this) {
                case EXECUTABLE -> client.getExecutableJobExceptionStacktrace(jobId);
                case TIMER -> client.getTimerJobExceptionStacktrace(jobId);
                case SUSPENDED -> client.getSuspendedJobExceptionStacktrace(jobId);
                case DEADLETTER -> client.getDeadletterJobExceptionStacktrace(jobId);
            };
        }
    }
}