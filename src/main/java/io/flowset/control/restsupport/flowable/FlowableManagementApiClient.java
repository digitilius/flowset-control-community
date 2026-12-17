/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Flowable management REST API used by the job and (later) incident adapters. Paths are relative to the engine base
 * URL ({@code /process-api}).
 */
public interface FlowableManagementApiClient {

  String PATH_EXECUTABLE_JOBS = "/management/jobs";
  String PATH_TIMER_JOBS = "/management/timer-jobs";
  String PATH_SUSPENDED_JOBS = "/management/suspended-jobs";
  String PATH_DEADLETTER_JOBS = "/management/deadletter-jobs";

  @GetMapping(value = PATH_EXECUTABLE_JOBS, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<FlowableDataResponse<FlowableJobResponse>> listExecutableJobs(
      @RequestParam(value = "id", required = false) String id,
      @RequestParam(value = "processInstanceId", required = false) String processInstanceId,
      @RequestParam(value = "executionId", required = false) String executionId,
      @RequestParam(value = "processDefinitionId", required = false) String processDefinitionId,
      @RequestParam(value = "withException", required = false) Boolean withException,
      @RequestParam(value = "exceptionMessage", required = false) String exceptionMessage,
      @RequestParam(value = "dueBefore", required = false) String dueBefore,
      @RequestParam(value = "dueAfter", required = false) String dueAfter,
      @RequestParam(value = "timersOnly", required = false) Boolean timersOnly,
      @RequestParam(value = "messagesOnly", required = false) Boolean messagesOnly,
      @RequestParam(value = "tenantId", required = false) String tenantId,
      @RequestParam(value = "withoutTenantId", required = false) Boolean withoutTenantId,
      @RequestParam(value = "start", required = false) Integer start,
      @RequestParam(value = "size", required = false) Integer size,
      @RequestParam(value = "sort", required = false) String sort,
      @RequestParam(value = "order", required = false) String order);

  @GetMapping(value = PATH_TIMER_JOBS, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<FlowableDataResponse<FlowableJobResponse>> listTimerJobs(
      @RequestParam(value = "id", required = false) String id,
      @RequestParam(value = "processInstanceId", required = false) String processInstanceId,
      @RequestParam(value = "executionId", required = false) String executionId,
      @RequestParam(value = "processDefinitionId", required = false) String processDefinitionId,
      @RequestParam(value = "withException", required = false) Boolean withException,
      @RequestParam(value = "exceptionMessage", required = false) String exceptionMessage,
      @RequestParam(value = "dueBefore", required = false) String dueBefore,
      @RequestParam(value = "dueAfter", required = false) String dueAfter,
      @RequestParam(value = "timersOnly", required = false) Boolean timersOnly,
      @RequestParam(value = "messagesOnly", required = false) Boolean messagesOnly,
      @RequestParam(value = "tenantId", required = false) String tenantId,
      @RequestParam(value = "withoutTenantId", required = false) Boolean withoutTenantId,
      @RequestParam(value = "start", required = false) Integer start,
      @RequestParam(value = "size", required = false) Integer size,
      @RequestParam(value = "sort", required = false) String sort,
      @RequestParam(value = "order", required = false) String order);

  @GetMapping(value = PATH_SUSPENDED_JOBS, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<FlowableDataResponse<FlowableJobResponse>> listSuspendedJobs(
      @RequestParam(value = "id", required = false) String id,
      @RequestParam(value = "processInstanceId", required = false) String processInstanceId,
      @RequestParam(value = "executionId", required = false) String executionId,
      @RequestParam(value = "processDefinitionId", required = false) String processDefinitionId,
      @RequestParam(value = "withException", required = false) Boolean withException,
      @RequestParam(value = "exceptionMessage", required = false) String exceptionMessage,
      @RequestParam(value = "dueBefore", required = false) String dueBefore,
      @RequestParam(value = "dueAfter", required = false) String dueAfter,
      @RequestParam(value = "timersOnly", required = false) Boolean timersOnly,
      @RequestParam(value = "messagesOnly", required = false) Boolean messagesOnly,
      @RequestParam(value = "tenantId", required = false) String tenantId,
      @RequestParam(value = "withoutTenantId", required = false) Boolean withoutTenantId,
      @RequestParam(value = "start", required = false) Integer start,
      @RequestParam(value = "size", required = false) Integer size,
      @RequestParam(value = "sort", required = false) String sort,
      @RequestParam(value = "order", required = false) String order);

  @GetMapping(value = PATH_DEADLETTER_JOBS, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<FlowableDataResponse<FlowableJobResponse>> listDeadletterJobs(
      @RequestParam(value = "id", required = false) String id,
      @RequestParam(value = "processInstanceId", required = false) String processInstanceId,
      @RequestParam(value = "executionId", required = false) String executionId,
      @RequestParam(value = "processDefinitionId", required = false) String processDefinitionId,
      @RequestParam(value = "withException", required = false) Boolean withException,
      @RequestParam(value = "exceptionMessage", required = false) String exceptionMessage,
      @RequestParam(value = "dueBefore", required = false) String dueBefore,
      @RequestParam(value = "dueAfter", required = false) String dueAfter,
      @RequestParam(value = "timersOnly", required = false) Boolean timersOnly,
      @RequestParam(value = "messagesOnly", required = false) Boolean messagesOnly,
      @RequestParam(value = "tenantId", required = false) String tenantId,
      @RequestParam(value = "withoutTenantId", required = false) Boolean withoutTenantId,
      @RequestParam(value = "start", required = false) Integer start,
      @RequestParam(value = "size", required = false) Integer size,
      @RequestParam(value = "sort", required = false) String sort,
      @RequestParam(value = "order", required = false) String order);

  @GetMapping(value = PATH_EXECUTABLE_JOBS + "/{jobId}", produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<FlowableJobResponse> getExecutableJob(@PathVariable("jobId") String jobId);

  @GetMapping(value = PATH_TIMER_JOBS + "/{jobId}", produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<FlowableJobResponse> getTimerJob(@PathVariable("jobId") String jobId);

  @GetMapping(value = PATH_SUSPENDED_JOBS + "/{jobId}", produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<FlowableJobResponse> getSuspendedJob(@PathVariable("jobId") String jobId);

  @GetMapping(value = PATH_DEADLETTER_JOBS + "/{jobId}", produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<FlowableJobResponse> getDeadletterJob(@PathVariable("jobId") String jobId);

  @DeleteMapping(PATH_EXECUTABLE_JOBS + "/{jobId}")
  ResponseEntity<Void> deleteExecutableJob(@PathVariable("jobId") String jobId);

  @DeleteMapping(PATH_TIMER_JOBS + "/{jobId}")
  ResponseEntity<Void> deleteTimerJob(@PathVariable("jobId") String jobId);

  @DeleteMapping(PATH_SUSPENDED_JOBS + "/{jobId}")
  ResponseEntity<Void> deleteSuspendedJob(@PathVariable("jobId") String jobId);

  @DeleteMapping(PATH_DEADLETTER_JOBS + "/{jobId}")
  ResponseEntity<Void> deleteDeadletterJob(@PathVariable("jobId") String jobId);

  @GetMapping(value = PATH_EXECUTABLE_JOBS + "/{jobId}/exception-stacktrace",
      produces = MediaType.TEXT_PLAIN_VALUE)
  ResponseEntity<String> getExecutableJobExceptionStacktrace(@PathVariable("jobId") String jobId);

  @GetMapping(value = PATH_TIMER_JOBS + "/{jobId}/exception-stacktrace", produces = MediaType.TEXT_PLAIN_VALUE)
  ResponseEntity<String> getTimerJobExceptionStacktrace(@PathVariable("jobId") String jobId);

  @GetMapping(value = PATH_SUSPENDED_JOBS + "/{jobId}/exception-stacktrace",
      produces = MediaType.TEXT_PLAIN_VALUE)
  ResponseEntity<String> getSuspendedJobExceptionStacktrace(@PathVariable("jobId") String jobId);

  @GetMapping(value = PATH_DEADLETTER_JOBS + "/{jobId}/exception-stacktrace",
      produces = MediaType.TEXT_PLAIN_VALUE)
  ResponseEntity<String> getDeadletterJobExceptionStacktrace(@PathVariable("jobId") String jobId);

  @PostMapping(value = PATH_EXECUTABLE_JOBS + "/{jobId}",
      consumes = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<Void> executeExecutableJob(@PathVariable("jobId") String jobId,
                                            @RequestBody FlowableJobActionRequest request);

  @PostMapping(value = PATH_TIMER_JOBS + "/{jobId}",
      consumes = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<Void> actOnTimerJob(@PathVariable("jobId") String jobId,
                                     @RequestBody FlowableTimerJobActionRequest request);

  @PostMapping(value = PATH_DEADLETTER_JOBS + "/{jobId}",
      consumes = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<Void> moveDeadletterJob(@PathVariable("jobId") String jobId,
                                         @RequestBody FlowableJobActionRequest request);
}