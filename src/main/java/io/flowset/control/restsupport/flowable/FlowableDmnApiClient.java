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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;

/**
 * Thin client of the Flowable DMN API. Paths are relative to the DMN API base URL ({@code /dmn-api}).
 */
public interface FlowableDmnApiClient {

    String PATH_DECISIONS = "/dmn-repository/decisions";
    String PATH_DEPLOYMENTS = "/dmn-repository/deployments";
    String PATH_HISTORIC_DECISION_EXECUTIONS = "/dmn-history/historic-decision-executions";
    String PATH_DMN_ENGINE = "/dmn-management/engine";

    @GetMapping(value = PATH_DMN_ENGINE, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableEngineInfo> getDmnEngineInfo();

    @GetMapping(value = PATH_DECISIONS, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDataResponse<FlowableDecision>> listDecisions(
            @RequestParam(value = "key", required = false) String key,
            @RequestParam(value = "keyLike", required = false) String keyLike,
            @RequestParam(value = "name", required = false) String name,
            @RequestParam(value = "nameLike", required = false) String nameLike,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "categoryLike", required = false) String categoryLike,
            @RequestParam(value = "resourceName", required = false) String resourceName,
            @RequestParam(value = "resourceNameLike", required = false) String resourceNameLike,
            @RequestParam(value = "version", required = false) Integer version,
            @RequestParam(value = "latest", required = false) Boolean latest,
            @RequestParam(value = "deploymentId", required = false) String deploymentId,
            @RequestParam(value = "parentDeploymentId", required = false) String parentDeploymentId,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "withoutTenantId", required = false) Boolean withoutTenantId,
            @RequestParam(value = "decisionType", required = false) String decisionType,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    @GetMapping(value = PATH_DECISIONS + "/{decisionId}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDecision> getDecision(@PathVariable("decisionId") String decisionId);

    @GetMapping(value = PATH_DECISIONS + "/{decisionId}/resourcedata", produces = MediaType.TEXT_XML_VALUE)
    ResponseEntity<byte[]> getDecisionResourceData(@PathVariable("decisionId") String decisionId);

    @GetMapping(value = PATH_DEPLOYMENTS + "/{deploymentId}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDmnDeployment> getDeployment(@PathVariable("deploymentId") String deploymentId);

    @PostMapping(value = PATH_DEPLOYMENTS,
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDmnDeployment> createDeployment(
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "tenantId", required = false) String tenantId);

    @DeleteMapping(PATH_DEPLOYMENTS + "/{deploymentId}")
    ResponseEntity<Void> deleteDeployment(@PathVariable("deploymentId") String deploymentId);

    @GetMapping(value = PATH_HISTORIC_DECISION_EXECUTIONS, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDataResponse<FlowableHistoricDecisionExecution>> listHistoricDecisionExecutions(
            @RequestParam(value = "id", required = false) String id,
            @RequestParam(value = "decisionDefinitionId", required = false) String decisionDefinitionId,
            @RequestParam(value = "deploymentId", required = false) String deploymentId,
            @RequestParam(value = "decisionKey", required = false) String decisionKey,
            @RequestParam(value = "activityId", required = false) String activityId,
            @RequestParam(value = "executionId", required = false) String executionId,
            @RequestParam(value = "instanceId", required = false) String instanceId,
            @RequestParam(value = "scopeType", required = false) String scopeType,
            @RequestParam(value = "withoutScopeType", required = false) Boolean withoutScopeType,
            @RequestParam(value = "processInstanceIdWithChildren", required = false) String processInstanceIdWithChildren,
            @RequestParam(value = "failed", required = false) Boolean failed,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "withoutTenantId", required = false) Boolean withoutTenantId,
            @RequestParam(value = "start", required = false) Integer start,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "sort", required = false) String sort,
            @RequestParam(value = "order", required = false) String order);

    @GetMapping(value = PATH_HISTORIC_DECISION_EXECUTIONS + "/{executionId}",
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableHistoricDecisionExecution> getHistoricDecisionExecution(
            @PathVariable("executionId") String executionId);

    @GetMapping(value = PATH_HISTORIC_DECISION_EXECUTIONS + "/{executionId}/auditdata",
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FlowableDecisionAuditData> getHistoricDecisionExecutionAuditData(
            @PathVariable("executionId") String executionId);
}