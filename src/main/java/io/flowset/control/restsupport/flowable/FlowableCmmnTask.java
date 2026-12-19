/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One CMMN runtime human task from {@code GET /cmmn-runtime/tasks}.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableCmmnTask {

    private String id;
    private String url;
    private String owner;
    private String assignee;
    private String delegationState;
    private String name;
    private String description;
    private String createTime;
    private String dueDate;
    private Integer priority;
    private Boolean suspended;
    private String claimTime;
    private String taskDefinitionKey;
    private String scopeDefinitionId;
    private String scopeId;
    private String subScopeId;
    private String scopeType;
    private String propagatedStageInstanceId;
    private String tenantId;
    private String formKey;
    private String caseInstanceId;
    private String planItemInstanceId;
}