/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One runtime plan item instance from {@code GET /cmmn-runtime/plan-item-instances}.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowablePlanItemInstance {

    private String id;
    private String url;
    private String name;
    private String caseInstanceId;
    private String caseDefinitionId;
    private String stageInstanceId;
    private String planItemDefinitionId;
    private String planItemDefinitionType;
    private String state;
    private boolean stage;
    private String elementId;
    private String createTime;
    private String endedTime;
    private String completedTime;
    private String terminatedTime;
    private String startUserId;
    private String assignee;
    private String tenantId;
}