/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One historic plan item instance from {@code GET /cmmn-history/historic-planitem-instances}.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableHistoricPlanItemInstance {

    private String id;
    private String name;
    private String state;
    private String caseDefinitionId;
    private String caseInstanceId;
    private String stageInstanceId;
    private boolean stage;
    private String elementId;
    private String planItemDefinitionId;
    private String planItemDefinitionType;
    private String createTime;
    private String endedTime;
    private String completedTime;
    private String terminatedTime;
    private String startUserId;
    private String assignee;
    private String tenantId;
}