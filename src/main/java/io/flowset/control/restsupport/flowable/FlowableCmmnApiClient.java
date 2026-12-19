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

import java.util.List;

/**
 * Thin client of the Flowable CMMN API. Paths are relative to the CMMN API base URL ({@code /cmmn-api}).
 */
public interface FlowableCmmnApiClient {

    String PATH_CASE_DEFINITIONS = "/cmmn-repository/case-definitions";
    String PATH_DEPLOYMENTS = "/cmmn-repository/deployments";
    String PATH_RUNTIME_CASE_INSTANCES = "/cmmn-runtime/case-instances";
    String PATH_PLAN_ITEM_INSTANCES = "/cmmn-runtime/plan-item-instances";
    String PATH_HISTORIC_CASE_INSTANCES = "/cmmn-history/historic-case-instances";
    String PATH_HISTORIC_PLAN_ITEM_INSTANCES = "/cmmn-history/historic-planitem-instances";
    String PATH_HISTORIC_MILESTONE_INSTANCES = "/cmmn-history/historic-milestone-instances";
    String PATH_HISTORIC_VARIABLE_INSTANCES = "/cmmn-history/historic-variable-instances";
    String PATH_CMMN_TASKS = "/cmmn-runtime/tasks";

    @GetMapping(value = PATH_CASE_DEFINITIONS, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDataResponse<FlowableCaseDefinition>> listCaseDefinitions(
            @RequestParam(value = "key", required = false) String key,
            @RequestParam(value = "keyLike", required = false) String keyLike,
            @RequestParam(value = "name", required = false) String name,
            @RequestParam(value = "nameLike", required = false) String nameLike,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "categoryLike", required = false) String categoryLike,
            @RequestParam(value = "version", required = false) Integer version,
            @RequestParam(value = "latest", required = false) Boolean latest,
            @RequestParam(value = "deploymentId", required = false) String deploymentId,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "withoutTenantId", required = false) Boolean withoutTenantId,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    @GetMapping(value = PATH_CASE_DEFINITIONS + "/{caseDefinitionId}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableCaseDefinition> getCaseDefinition(
            @PathVariable("caseDefinitionId") String caseDefinitionId);

    @GetMapping(PATH_CASE_DEFINITIONS + "/{caseDefinitionId}/resourcedata")
    ResponseEntity<byte[]> getCaseDefinitionResourceData(
            @PathVariable("caseDefinitionId") String caseDefinitionId);

    @GetMapping(PATH_CASE_DEFINITIONS + "/{caseDefinitionId}/image")
    ResponseEntity<byte[]> getCaseDefinitionImage(
            @PathVariable("caseDefinitionId") String caseDefinitionId);

    @GetMapping(value = PATH_DEPLOYMENTS + "/{deploymentId}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableCmmnDeployment> getDeployment(@PathVariable("deploymentId") String deploymentId);

    @PostMapping(value = PATH_DEPLOYMENTS,
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableCmmnDeployment> createDeployment(
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "tenantId", required = false) String tenantId);

    @DeleteMapping(PATH_DEPLOYMENTS + "/{deploymentId}")
    ResponseEntity<Void> deleteDeployment(@PathVariable("deploymentId") String deploymentId);

    @GetMapping(value = PATH_RUNTIME_CASE_INSTANCES, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDataResponse<FlowableCaseInstance>> listCaseInstances(
            @RequestParam(value = "id", required = false) String id,
            @RequestParam(value = "caseDefinitionId", required = false) String caseDefinitionId,
            @RequestParam(value = "caseDefinitionKey", required = false) String caseDefinitionKey,
            @RequestParam(value = "businessKey", required = false) String businessKey,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "withoutTenantId", required = false) Boolean withoutTenantId,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    @GetMapping(value = PATH_RUNTIME_CASE_INSTANCES + "/{caseInstanceId}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableCaseInstance> getCaseInstance(@PathVariable("caseInstanceId") String caseInstanceId);

    @PostMapping(value = PATH_RUNTIME_CASE_INSTANCES,
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableCaseInstance> createCaseInstance(@RequestBody FlowableCaseInstanceCreateRequest request);

    @DeleteMapping(PATH_RUNTIME_CASE_INSTANCES + "/{caseInstanceId}")
    ResponseEntity<Void> deleteCaseInstance(@PathVariable("caseInstanceId") String caseInstanceId);

    @GetMapping(PATH_RUNTIME_CASE_INSTANCES + "/{caseInstanceId}/diagram")
    ResponseEntity<byte[]> getCaseInstanceDiagram(@PathVariable("caseInstanceId") String caseInstanceId);

    @GetMapping(value = PATH_RUNTIME_CASE_INSTANCES + "/{caseInstanceId}/stage-overview",
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<List<FlowableCaseStage>> getCaseInstanceStageOverview(
            @PathVariable("caseInstanceId") String caseInstanceId);

    @GetMapping(value = PATH_RUNTIME_CASE_INSTANCES + "/{caseInstanceId}/variables",
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<List<FlowableRestVariable>> getCaseInstanceVariables(
            @PathVariable("caseInstanceId") String caseInstanceId);

    @GetMapping(value = PATH_PLAN_ITEM_INSTANCES, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDataResponse<FlowablePlanItemInstance>> listPlanItemInstances(
            @RequestParam(value = "caseInstanceId", required = false) String caseInstanceId,
            @RequestParam(value = "stageInstanceId", required = false) String stageInstanceId,
            @RequestParam(value = "planItemDefinitionId", required = false) String planItemDefinitionId,
            @RequestParam(value = "planItemDefinitionType", required = false) String planItemDefinitionType,
            @RequestParam(value = "state", required = false) String state,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    @GetMapping(value = PATH_HISTORIC_CASE_INSTANCES, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDataResponse<FlowableHistoricCaseInstance>> listHistoricCaseInstances(
            @RequestParam(value = "caseInstanceId", required = false) String caseInstanceId,
            @RequestParam(value = "caseDefinitionId", required = false) String caseDefinitionId,
            @RequestParam(value = "caseDefinitionKey", required = false) String caseDefinitionKey,
            @RequestParam(value = "businessKey", required = false) String businessKey,
            @RequestParam(value = "finished", required = false) Boolean finished,
            @RequestParam(value = "state", required = false) String state,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "withoutTenantId", required = false) Boolean withoutTenantId,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    @GetMapping(value = PATH_HISTORIC_CASE_INSTANCES + "/{caseInstanceId}",
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableHistoricCaseInstance> getHistoricCaseInstance(
            @PathVariable("caseInstanceId") String caseInstanceId);

    @GetMapping(value = PATH_HISTORIC_CASE_INSTANCES + "/{caseInstanceId}/stage-overview",
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<List<FlowableCaseStage>> getHistoricCaseInstanceStageOverview(
            @PathVariable("caseInstanceId") String caseInstanceId);

    @GetMapping(value = PATH_HISTORIC_PLAN_ITEM_INSTANCES, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDataResponse<FlowableHistoricPlanItemInstance>> listHistoricPlanItemInstances(
            @RequestParam(value = "caseInstanceId", required = false) String caseInstanceId,
            @RequestParam(value = "planItemDefinitionId", required = false) String planItemDefinitionId,
            @RequestParam(value = "state", required = false) String state,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    @GetMapping(value = PATH_HISTORIC_MILESTONE_INSTANCES, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDataResponse<FlowableHistoricMilestoneInstance>> listHistoricMilestoneInstances(
            @RequestParam(value = "caseInstanceId", required = false) String caseInstanceId,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    @GetMapping(value = PATH_HISTORIC_VARIABLE_INSTANCES, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDataResponse<FlowableCmmnHistoricVariableInstance>> listHistoricVariableInstances(
            @RequestParam(value = "caseInstanceId", required = false) String caseInstanceId,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    @GetMapping(value = PATH_CMMN_TASKS, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDataResponse<FlowableCmmnTask>> listCmmnTasks(
            @RequestParam(value = "scopeId", required = false) String scopeId,
            @RequestParam(value = "scopeType", required = false) String scopeType,
            @RequestParam(value = "caseInstanceId", required = false) String caseInstanceId,
            @RequestParam(value = "planItemInstanceId", required = false) String planItemInstanceId,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    @GetMapping(value = PATH_CMMN_TASKS + "/{taskId}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableCmmnTask> getCmmnTask(@PathVariable("taskId") String taskId);

    @PostMapping(value = PATH_CMMN_TASKS + "/{taskId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> executeCmmnTaskAction(
            @PathVariable("taskId") String taskId,
            @RequestBody FlowableCmmnTaskActionRequest request);

    @PutMapping(value = PATH_CMMN_TASKS + "/{taskId}",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableCmmnTask> updateCmmnTask(
            @PathVariable("taskId") String taskId,
            @RequestBody FlowableCmmnTaskUpdateRequest request);
}