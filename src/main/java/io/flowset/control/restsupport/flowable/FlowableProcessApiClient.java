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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * Thin client of the Flowable Process API. Paths are relative to the engine base URL, which already contains the
 * servlet prefix ({@code /process-api} on digitilius/flowable-engine, {@code /flowable-rest/service} on
 * flowable/flowable-rest). Only the calls used by the current adapter are declared.
 */
public interface FlowableProcessApiClient {

    /**
     * Engine name and version. On digitilius/flowable-engine this path is under {@code /management/**} and answers
     * only to the administrator account.
     */
    @GetMapping(value = "/management/engine", produces = "application/json")
    ResponseEntity<FlowableEngineInfo> getEngineInfo();

    /**
     * One page of deployments. {@code size} must be set: without it Flowable returns
     * {@link FlowableQueries#DEFAULT_PAGE_SIZE} rows.
     */
    @GetMapping(value = "/repository/deployments", produces = "application/json")
    ResponseEntity<FlowableDataResponse<FlowableDeployment>> listDeployments(
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order,
            @RequestParam(value = "nameLike", required = false) String nameLike,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "withoutTenantId", required = false) Boolean withoutTenantId);

    @PostMapping(value = "/repository/deployments",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDeployment> createDeployment(
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "deploymentName", required = false) String deploymentName,
            @RequestParam(value = "tenantId", required = false) String tenantId);

    @DeleteMapping("/repository/deployments/{deploymentId}")
    ResponseEntity<Void> deleteDeployment(
            @PathVariable("deploymentId") String deploymentId,
            @RequestParam(value = "cascade", required = false) Boolean cascade);

    @GetMapping(value = "/repository/deployments/{deploymentId}", produces = "application/json")
    ResponseEntity<FlowableDeployment> getDeployment(
            @PathVariable("deploymentId") String deploymentId);

    @GetMapping(value = "/repository/deployments/{deploymentId}/resources", produces = "application/json")
    ResponseEntity<List<FlowableDeploymentResource>> getDeploymentResources(
            @PathVariable("deploymentId") String deploymentId);

    /**
     * Downloads resource data. The parameter is a full absolute URI with the resource name already percent-encoded as
     * one path segment: Spring Cloud's {@code SpringMvcContract} does not process Feign's {@code @Param} and expands
     * path variables through Feign's URI template, which decodes {@code %2F} back to {@code /} by default.
     */
    @GetMapping
    ResponseEntity<byte[]> getDeploymentResourceData(URI resourceDataUri);

    /**
     * One page of process definitions. {@code size} must be set to avoid Flowable's default ten-row page.
     */
    @GetMapping(value = "/repository/process-definitions", produces = "application/json")
    ResponseEntity<FlowableDataResponse<FlowableProcessDefinition>> listProcessDefinitions(
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order,
            @RequestParam(value = "key", required = false) String key,
            @RequestParam(value = "keyLike", required = false) String keyLike,
            @RequestParam(value = "nameLike", required = false) String nameLike,
            @RequestParam(value = "version", required = false) Integer version,
            @RequestParam(value = "deploymentId", required = false) String deploymentId,
            @RequestParam(value = "suspended", required = false) Boolean suspended,
            @RequestParam(value = "latest", required = false) Boolean latest,
            @RequestParam(value = "tenantId", required = false) String tenantId);

    @GetMapping(value = "/repository/process-definitions/{processDefinitionId}", produces = "application/json")
    ResponseEntity<FlowableProcessDefinition> getProcessDefinition(
            @PathVariable("processDefinitionId") String processDefinitionId);

    @PutMapping(value = "/repository/process-definitions/{processDefinitionId}",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableProcessDefinition> updateProcessDefinition(
            @PathVariable("processDefinitionId") String processDefinitionId,
            @RequestBody FlowableProcessDefinitionActionRequest request);

    @GetMapping("/repository/process-definitions/{processDefinitionId}/resourcedata")
    ResponseEntity<String> getProcessDefinitionResourceData(
            @PathVariable("processDefinitionId") String processDefinitionId);

    /**
     * One page of runtime process instances. This is the query endpoint, not {@code /runtime/process-instances}, which
     * starts a process. {@code size} must be set because Flowable defaults to ten rows.
     */
    @PostMapping(value = "/runtime/process-instances",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableProcessInstance> createProcessInstance(
            @RequestBody FlowableProcessInstanceCreateRequest request);

    @PutMapping(value = "/runtime/process-instances/{processInstanceId}",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableProcessInstance> updateProcessInstance(
            @PathVariable("processInstanceId") String processInstanceId,
            @RequestBody FlowableProcessInstanceActionRequest request);

    @DeleteMapping("/runtime/process-instances/{processInstanceId}")
    ResponseEntity<Void> deleteProcessInstance(
            @PathVariable("processInstanceId") String processInstanceId,
            @RequestParam(value = "deleteReason", required = false) String deleteReason);

    @PostMapping(value = "/query/process-instances", consumes = "application/json", produces = "application/json")
    ResponseEntity<FlowableDataResponse<FlowableProcessInstance>> queryProcessInstances(
            @RequestBody FlowableProcessInstanceQueryRequest queryRequest,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    /**
     * One page of historic process instances. Filters are sent in the JSON body, paging and sort in query parameters.
     */
    @PostMapping(value = "/query/historic-process-instances", consumes = "application/json", produces = "application/json")
    ResponseEntity<FlowableDataResponse<FlowableHistoricProcessInstance>> queryHistoricProcessInstances(
            @RequestBody FlowableHistoricProcessInstanceQueryRequest queryRequest,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    @GetMapping(value = "/history/historic-process-instances/{processInstanceId}", produces = "application/json")
    ResponseEntity<FlowableHistoricProcessInstance> getHistoricProcessInstance(
            @PathVariable("processInstanceId") String processInstanceId);

    /**
     * One page of runtime user tasks. This is the query endpoint, not {@code /runtime/tasks}, which creates a task.
     */
    @PostMapping(value = "/query/tasks", consumes = "application/json", produces = "application/json")
    ResponseEntity<FlowableDataResponse<FlowableTask>> queryTasks(
            @RequestBody FlowableTaskQueryRequest queryRequest,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    /**
     * One runtime task by id.
     */
    @GetMapping(value = "/runtime/tasks/{taskId}", produces = "application/json")
    ResponseEntity<FlowableTask> getTask(@PathVariable("taskId") String taskId);

    @PutMapping(value = "/runtime/tasks/{taskId}",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableTask> updateTask(
            @PathVariable("taskId") String taskId,
            @RequestBody FlowableTaskUpdateRequest request);

    @PostMapping(value = "/runtime/tasks/{taskId}",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> executeTaskAction(
            @PathVariable("taskId") String taskId,
            @RequestBody FlowableTaskActionRequest request);

    /**
     * One page of historic user tasks. Filters are sent in the JSON body, paging and sort in query parameters.
     */
    @PostMapping(value = "/query/historic-task-instances", consumes = "application/json", produces = "application/json")
    ResponseEntity<FlowableDataResponse<FlowableHistoricTaskInstance>> queryHistoricTaskInstances(
            @RequestBody FlowableHistoricTaskQueryRequest queryRequest,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    @GetMapping(value = "/history/historic-task-instances/{taskId}", produces = "application/json")
    ResponseEntity<FlowableHistoricTaskInstance> getHistoricTaskInstance(
            @PathVariable("taskId") String taskId);

    /**
     * One page of historic activity instances, used to resolve a task id for an activity instance id.
     */
    @PostMapping(value = "/query/historic-activity-instances", consumes = "application/json", produces = "application/json")
    ResponseEntity<FlowableDataResponse<FlowableHistoricActivityInstance>> queryHistoricActivityInstances(
            @RequestBody Map<String, String> queryRequest,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size);

    /**
     * One page of historic activity instances. Filters are sent in the JSON body, paging and sort in query parameters.
     */
    @PostMapping(value = "/query/historic-activity-instances", consumes = "application/json", produces = "application/json")
    ResponseEntity<FlowableDataResponse<FlowableHistoricActivityInstance>> queryHistoricActivityInstances(
            @RequestBody FlowableHistoricActivityInstanceQueryRequest queryRequest,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    /**
     * One page of runtime activity instances. Filters are sent in the JSON body, paging and sort in query parameters.
     */
    @PostMapping(value = "/query/activity-instances", consumes = "application/json", produces = "application/json")
    ResponseEntity<FlowableDataResponse<FlowableHistoricActivityInstance>> queryActivityInstances(
            @RequestBody FlowableActivityInstanceQueryRequest queryRequest,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    /**
     * One page of executions. Filters are sent in the JSON body, paging and sort in query parameters.
     */
    @PostMapping(value = "/query/executions", consumes = "application/json", produces = "application/json")
    ResponseEntity<FlowableDataResponse<FlowableExecution>> queryExecutions(
            @RequestBody FlowableExecutionQueryRequest queryRequest,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);
    /**
     * One page of runtime variable instances. Filters are sent in the JSON body, paging and sort in query parameters.
     */
    @PostMapping(value = "/query/variable-instances", consumes = "application/json", produces = "application/json")
    ResponseEntity<FlowableDataResponse<FlowableVariableInstanceResponse>> queryVariableInstances(
            @RequestBody FlowableVariableQueryRequest queryRequest,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    /**
     * One page of historic variable instances. Filters are sent in the JSON body, paging and sort in query parameters.
     */
    @PostMapping(value = "/query/historic-variable-instances", consumes = "application/json", produces = "application/json")
    ResponseEntity<FlowableDataResponse<FlowableVariableInstanceResponse>> queryHistoricVariableInstances(
            @RequestBody FlowableVariableQueryRequest queryRequest,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    /**
     * Raw binary or serializable data of a runtime variable instance.
     */
    @GetMapping("/runtime/variable-instances/{varInstanceId}/data")
    ResponseEntity<byte[]> getVariableInstanceBinary(
            @PathVariable("varInstanceId") String varInstanceId);

    @PutMapping(value = "/runtime/executions/{executionId}/variables",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> upsertExecutionVariables(
            @PathVariable("executionId") String executionId,
            @RequestBody List<FlowableRestVariable> variables);

    @PutMapping(value = "/runtime/process-instances/{processInstanceId}/variables",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> upsertProcessInstanceVariables(
            @PathVariable("processInstanceId") String processInstanceId,
            @RequestBody List<FlowableRestVariable> variables);

    @DeleteMapping("/runtime/executions/{executionId}/variables/{variableName}")
    ResponseEntity<Void> deleteExecutionVariable(
            @PathVariable("executionId") String executionId,
            @PathVariable("variableName") String variableName,
            @RequestParam(value = "scope", required = false) String scope);

    @DeleteMapping("/runtime/process-instances/{processInstanceId}/variables/{variableName}")
    ResponseEntity<Void> deleteProcessInstanceVariable(
            @PathVariable("processInstanceId") String processInstanceId,
            @PathVariable("variableName") String variableName,
            @RequestParam(value = "scope", required = false) String scope);

    @PostMapping(value = "/runtime/executions/{executionId}/variables",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableRestVariable> createExecutionBinaryVariable(
            @PathVariable("executionId") String executionId,
            @RequestPart("name") String name,
            @RequestPart("type") String type,
            @RequestPart(value = "scope", required = false) String scope,
            @RequestPart(ByteArrayMultipartFile.PART_NAME) MultipartFile file);

    @PutMapping(value = "/runtime/executions/{executionId}/variables/{variableName}",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableRestVariable> updateExecutionBinaryVariable(
            @PathVariable("executionId") String executionId,
            @PathVariable("variableName") String variableName,
            @RequestPart("name") String name,
            @RequestPart("type") String type,
            @RequestPart(value = "scope", required = false) String scope,
            @RequestPart(ByteArrayMultipartFile.PART_NAME) MultipartFile file);

    @PostMapping(value = "/runtime/process-instances/{processInstanceId}/variables",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableRestVariable> createProcessInstanceBinaryVariable(
            @PathVariable("processInstanceId") String processInstanceId,
            @RequestPart("name") String name,
            @RequestPart("type") String type,
            @RequestPart(ByteArrayMultipartFile.PART_NAME) MultipartFile file);

    @PutMapping(value = "/runtime/process-instances/{processInstanceId}/variables/{variableName}",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableRestVariable> updateProcessInstanceBinaryVariable(
            @PathVariable("processInstanceId") String processInstanceId,
            @PathVariable("variableName") String variableName,
            @RequestPart("name") String name,
            @RequestPart("type") String type,
            @RequestPart(ByteArrayMultipartFile.PART_NAME) MultipartFile file);
}
