/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One historic user task returned by the Flowable Process API.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableHistoricTaskInstance {

    private String id;
    private String processDefinitionId;
    private String processInstanceId;
    private String executionId;
    private String name;
    private String description;
    private String deleteReason;
    private String owner;
    private String assignee;
    private String startTime;
    private String endTime;
    private Long durationInMillis;
    private String claimTime;
    private String taskDefinitionKey;
    private String formKey;
    private Integer priority;
    private String dueDate;
    private String parentTaskId;
    private String tenantId;
}
