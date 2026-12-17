/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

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
            @RequestParam(value = "order", required = false) String order);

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

    @GetMapping("/repository/process-definitions/{processDefinitionId}/resourcedata")
    ResponseEntity<String> getProcessDefinitionResourceData(
            @PathVariable("processDefinitionId") String processDefinitionId);
}
