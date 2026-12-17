/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.job.impl;

import feign.Request;
import feign.RequestTemplate;
import feign.Response;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.JobFilter;
import io.flowset.control.entity.job.JobData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.mapper.FlowableJobMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableJobActionRequest;
import io.flowset.control.restsupport.flowable.FlowableJobResponse;
import io.flowset.control.restsupport.flowable.FlowableManagementApiClient;
import io.flowset.control.restsupport.flowable.FlowableTimerJobActionRequest;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.job.JobLoadContext;
import io.jmix.core.Metadata;
import io.jmix.core.Sort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableJobServiceImplTest {

    private final FlowableManagementApiClient api = mock(FlowableManagementApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);

    private FlowableJobMapper jobMapper;
    private FlowableJobServiceImpl service;
    private BpmEngine engine;
    @BeforeEach
    void setUp() {
        Metadata metadata = mock(Metadata.class);
        when(metadata.create(JobData.class)).thenAnswer(invocation -> new JobData());
        jobMapper = new FlowableJobMapper(metadata);

        engine = mock(BpmEngine.class);
        when(engine.getBaseUrl()).thenReturn("http://localhost:8080/process-api");
        when(engineService.getSelectedEngine()).thenReturn(engine);
        when(authenticator.createLockAwareAuthInterceptor(engine)).thenReturn(template -> {
        });
        when(feignClientProvider.createClient(any())).thenAnswer(invocation -> api);
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");

        stubEmptyLists();

        service = new FlowableJobServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, jobMapper);
    }

    @Test
    @DisplayName("Merged list deduplicates jobs and marks suspended bucket")
    void givenJobsInAllBuckets_whenFindAll_thenMergedSortedPaged() {
        stubList(FlowableJobServiceImpl.FlowableJobBucket.EXECUTABLE, jobPage(
                job("job-exec", "pi-1", "act-a", 3, false), 1));
        stubList(FlowableJobServiceImpl.FlowableJobBucket.TIMER, jobPage(
                job("job-timer", "pi-1", "act-b", 1, false), 1));
        stubList(FlowableJobServiceImpl.FlowableJobBucket.SUSPENDED, jobPage(
                job("job-susp", "pi-2", "act-c", 2, false), 1));
        stubList(FlowableJobServiceImpl.FlowableJobBucket.DEADLETTER, jobPage(
                job("job-dead", "pi-3", "act-d", 0, true), 1));

        JobLoadContext context = new JobLoadContext()
                .setFirstResult(1)
                .setMaxResults(2)
                .setSort(Sort.by(Sort.Direction.ASC, "id"));

        List<JobData> jobs = service.findAll(context);

        assertThat(jobs).extracting(JobData::getJobId).containsExactly("job-exec", "job-susp");
        assertThat(jobs.get(1).getSuspended()).isTrue();
    }

    @Test
    @DisplayName("Activity filter is applied on element id after merging")
    void givenActivityFilter_whenFindAll_thenOnlyMatchingActivity() {
        stubList(FlowableJobServiceImpl.FlowableJobBucket.EXECUTABLE, jobPage(
                job("j1", "pi", "expected-activity", 1, false), 1));
        stubList(FlowableJobServiceImpl.FlowableJobBucket.TIMER, jobPage(
                job("j2", "pi", "other", 1, false), 1));

        JobFilter filter = new JobFilter();
        filter.setActivityId("expected-activity");

        List<JobData> jobs = service.findAll(new JobLoadContext().setFilter(filter));

        assertThat(jobs).hasSize(1);
        assertThat(jobs.getFirst().getFailedActivityId()).isEqualTo("expected-activity");
    }

    @Test
    @DisplayName("Job definition filter returns no jobs")
    void givenJobDefinitionFilter_whenFindAll_thenEmpty() {
        JobFilter filter = new JobFilter();
        filter.setJobDefinitionId("def-1");

        assertThat(service.findAll(new JobLoadContext().setFilter(filter))).isEmpty();
        assertThat(service.getCount(filter)).isZero();
    }

    @Test
    @DisplayName("Count sums totals from all buckets")
    void givenTotalsPerBucket_whenGetCount_thenSummed() {
        stubList(FlowableJobServiceImpl.FlowableJobBucket.EXECUTABLE, emptyPage(4));
        stubList(FlowableJobServiceImpl.FlowableJobBucket.TIMER, emptyPage(2));
        stubList(FlowableJobServiceImpl.FlowableJobBucket.SUSPENDED, emptyPage(1));
        stubList(FlowableJobServiceImpl.FlowableJobBucket.DEADLETTER, emptyPage(3));

        assertThat(service.getCount(null)).isEqualTo(10L);
    }

    @Test
    @DisplayName("findById falls through decoded Flowable 404 JSON from executable bucket")
    void givenDecodedNotFound_whenFindById_thenDeadletterResolved() {
        when(api.getExecutableJob("job-42")).thenThrow(flowableDecodedNotFound("job-42"));
        when(api.getTimerJob("job-42")).thenThrow(flowableDecodedNotFound("job-42"));
        when(api.getSuspendedJob("job-42")).thenThrow(flowableDecodedNotFound("job-42"));
        FlowableJobResponse dead = job("job-42", "pi", "act", 0, true);
        when(api.getDeadletterJob("job-42")).thenReturn(ResponseEntity.ok(dead));

        JobData result = service.findById("job-42");

        assertThat(result).isNotNull();
        assertThat(result.getJobId()).isEqualTo("job-42");
    }

    @Test
    @DisplayName("findById probes buckets until a job is found")
    void givenDeadletterJob_whenFindById_thenResolved() {
        when(api.getExecutableJob("job-42")).thenThrow(notFound());
        when(api.getTimerJob("job-42")).thenThrow(notFound());
        when(api.getSuspendedJob("job-42")).thenThrow(notFound());
        FlowableJobResponse dead = job("job-42", "pi", "act", 0, true);
        when(api.getDeadletterJob("job-42")).thenReturn(ResponseEntity.ok(dead));

        JobData job = service.findById("job-42");

        assertThat(job).isNotNull();
        assertThat(job.getRetries()).isZero();
        assertThat(job.getExceptionMessage()).isEqualTo("boom");
    }

    @Test
    @DisplayName("findById returns null when every bucket answers 404")
    void givenMissingJob_whenFindById_thenNull() {
        when(api.getExecutableJob("missing")).thenThrow(notFound());
        when(api.getTimerJob("missing")).thenThrow(notFound());
        when(api.getSuspendedJob("missing")).thenThrow(notFound());
        when(api.getDeadletterJob("missing")).thenThrow(notFound());

        assertThat(service.findById("missing")).isNull();
    }

    @Test
    @DisplayName("Deadletter retry issues move action")
    void givenDeadletterJob_whenSetJobRetries_thenMovePosted() {
        AtomicReference<FlowableJobActionRequest> body = new AtomicReference<>();
        when(api.getExecutableJob("dead-1")).thenThrow(notFound());
        when(api.getTimerJob("dead-1")).thenThrow(notFound());
        when(api.getSuspendedJob("dead-1")).thenThrow(notFound());
        when(api.getDeadletterJob("dead-1")).thenReturn(ResponseEntity.ok(job("dead-1", "pi", "a", 0, true)));
        when(api.moveDeadletterJob(any(), any())).thenAnswer(invocation -> {
            body.set(invocation.getArgument(1));
            return ResponseEntity.noContent().build();
        });

        service.setJobRetries("dead-1", 5);

        assertThat(body.get().getAction()).isEqualTo("move");
    }

    @Test
    @DisplayName("Executable retry issues execute action")
    void givenExecutableJob_whenSetJobRetries_thenExecutePosted() {
        AtomicReference<FlowableJobActionRequest> body = new AtomicReference<>();
        when(api.getExecutableJob("exec-1")).thenReturn(ResponseEntity.ok(job("exec-1", "pi", "a", 2, false)));
        when(api.executeExecutableJob(any(), any())).thenAnswer(invocation -> {
            body.set(invocation.getArgument(1));
            return ResponseEntity.noContent().build();
        });

        service.setJobRetries("exec-1", 3);

        assertThat(body.get().getAction()).isEqualTo("execute");
    }

    @Test
    @DisplayName("Suspended job retry is unsupported")
    void givenSuspendedJob_whenSetJobRetries_thenUnsupported() {
        when(api.getExecutableJob("s-1")).thenThrow(notFound());
        when(api.getTimerJob("s-1")).thenThrow(notFound());
        when(api.getSuspendedJob("s-1")).thenReturn(ResponseEntity.ok(job("s-1", "pi", "a", 1, false)));

        assertThatThrownBy(() -> service.setJobRetries("s-1", 2))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("suspended jobs");
    }

    @Test
    @DisplayName("Async retry runs synchronously and returns null batch")
    void givenJobIds_whenSetJobRetriesAsync_thenNullBatch() {
        when(api.getExecutableJob("exec-1")).thenReturn(ResponseEntity.ok(job("exec-1", "pi", "a", 2, false)));
        when(api.executeExecutableJob(any(), any())).thenReturn(ResponseEntity.noContent().build());

        assertThat(service.setJobRetriesAsync(List.of("exec-1"), 1)).isNull();
    }

    @Test
    @DisplayName("Stacktrace resolves job through decoded Flowable 404 from earlier buckets")
    void givenDecodedNotFound_whenGetErrorDetails_thenStacktraceFromDeadletter() {
        when(api.getExecutableJob("dead-1")).thenThrow(flowableDecodedNotFound("dead-1"));
        when(api.getTimerJob("dead-1")).thenThrow(flowableDecodedNotFound("dead-1"));
        when(api.getSuspendedJob("dead-1")).thenThrow(flowableDecodedNotFound("dead-1"));
        when(api.getDeadletterJob("dead-1")).thenReturn(ResponseEntity.ok(job("dead-1", "pi", "a", 0, true)));
        when(api.getDeadletterJobExceptionStacktrace("dead-1"))
                .thenReturn(ResponseEntity.ok("java.lang.RuntimeException: boom"));

        assertThat(service.getErrorDetails("dead-1")).isEqualTo("java.lang.RuntimeException: boom");
    }

    @Test
    @DisplayName("Stacktrace is loaded from the resolved bucket")
    void givenDeadletterJob_whenGetErrorDetails_thenStacktrace() {
        when(api.getExecutableJob("dead-1")).thenThrow(notFound());
        when(api.getTimerJob("dead-1")).thenThrow(notFound());
        when(api.getSuspendedJob("dead-1")).thenThrow(notFound());
        when(api.getDeadletterJob("dead-1")).thenReturn(ResponseEntity.ok(job("dead-1", "pi", "a", 0, true)));
        when(api.getDeadletterJobExceptionStacktrace("dead-1"))
                .thenReturn(ResponseEntity.ok("java.lang.RuntimeException: boom"));

        assertThat(service.getErrorDetails("dead-1")).isEqualTo("java.lang.RuntimeException: boom");
    }

    @Test
    @DisplayName("Per-job activate and suspend are unsupported")
    void givenJob_whenActivateOrSuspend_thenUnsupported() {
        assertThatThrownBy(() -> service.activateJob("x"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("activate");
        assertThatThrownBy(() -> service.suspendJob("x"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("suspend");
    }

    @Test
    @DisplayName("findJobDefinition always returns null")
    void whenFindJobDefinition_thenNull() {
        assertThat(service.findJobDefinition("any")).isNull();
    }

    @Test
    @DisplayName("Connection errors during load are wrapped")
    void givenConnectionFailure_whenGetCount_thenEngineConnectionFailed() {
        when(api.listExecutableJobs(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any())).thenThrow(new RuntimeException(new ConnectException("refused")));

        assertThatThrownBy(() -> service.getCount(null)).isInstanceOf(EngineConnectionFailedException.class);
    }

    @Test
    @DisplayName("Timer retry issues move on timer jobs")
    void givenTimerJob_whenSetJobRetries_thenTimerMovePosted() {
        AtomicReference<FlowableTimerJobActionRequest> body = new AtomicReference<>();
        when(api.getExecutableJob("t-1")).thenThrow(notFound());
        when(api.getTimerJob("t-1")).thenReturn(ResponseEntity.ok(job("t-1", "pi", "a", 1, false)));
        when(api.actOnTimerJob(any(), any())).thenAnswer(invocation -> {
            body.set(invocation.getArgument(1));
            return ResponseEntity.noContent().build();
        });

        service.setJobRetries("t-1", 2);

        assertThat(body.get().getAction()).isEqualTo("move");
    }

    private void stubEmptyLists() {
        for (FlowableJobServiceImpl.FlowableJobBucket bucket : FlowableJobServiceImpl.FlowableJobBucket.values()) {
            stubList(bucket, emptyPage(0));
        }
    }

    private void stubList(FlowableJobServiceImpl.FlowableJobBucket bucket,
                          FlowableDataResponse<FlowableJobResponse> page) {
        switch (bucket) {
            case EXECUTABLE -> when(api.listExecutableJobs(any(), any(), any(), any(), any(), any(), any(), any(),
                    any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(ResponseEntity.ok(page));
            case TIMER -> when(api.listTimerJobs(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                    any(), any(), any(), any(), any(), any())).thenReturn(ResponseEntity.ok(page));
            case SUSPENDED -> when(api.listSuspendedJobs(any(), any(), any(), any(), any(), any(), any(), any(),
                    any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(ResponseEntity.ok(page));
            case DEADLETTER -> when(api.listDeadletterJobs(any(), any(), any(), any(), any(), any(), any(), any(),
                    any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(ResponseEntity.ok(page));
        }
    }

    private static FlowableDataResponse<FlowableJobResponse> emptyPage(long total) {
        FlowableDataResponse<FlowableJobResponse> response = new FlowableDataResponse<>();
        response.setData(List.of());
        response.setTotal(total);
        return response;
    }

    private static FlowableDataResponse<FlowableJobResponse> jobPage(FlowableJobResponse job, long total) {
        FlowableDataResponse<FlowableJobResponse> response = new FlowableDataResponse<>();
        response.setData(List.of(job));
        response.setTotal(total);
        return response;
    }

    private static FlowableJobResponse job(String id, String processInstanceId, String elementId, int retries,
                                           boolean withException) {
        FlowableJobResponse job = new FlowableJobResponse();
        job.setId(id);
        job.setProcessInstanceId(processInstanceId);
        job.setElementId(elementId);
        job.setRetries(retries);
        job.setCreateTime("2024-01-15T10:00:00+0000");
        job.setDueDate("2024-01-15T11:00:00+0000");
        if (withException) {
            job.setExceptionMessage("boom");
        }
        return job;
    }

    private static feign.FeignException notFound() {
        Request request = Request.create(Request.HttpMethod.GET, "/management/jobs/x",
                java.util.Map.of(), null, new RequestTemplate());
        Response response = Response.builder()
                .status(404)
                .reason("Not Found")
                .request(request)
                .body("{}", StandardCharsets.UTF_8)
                .build();
        return feign.FeignException.errorStatus("get", response);
    }

    private static RuntimeException flowableDecodedNotFound(String jobId) {
        Request request = Request.create(Request.HttpMethod.GET, "/management/jobs/" + jobId,
                java.util.Map.of(), null, new RequestTemplate());
        String body = "{\"message\":\"Not found\",\"exception\":\"Could not find a job with id '%s'.\"}"
                .formatted(jobId);
        Response response = Response.builder()
                .status(404)
                .reason("Not Found")
                .request(request)
                .body(body, StandardCharsets.UTF_8)
                .build();
        Exception decoded = new FlowableFeignErrorDecoder()
                .decode("FlowableManagementApiClient#getExecutableJob(String)", response);
        if (decoded instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        throw new RuntimeException(decoded);
    }

}