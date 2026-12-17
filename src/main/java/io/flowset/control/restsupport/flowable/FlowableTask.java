/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One runtime user task returned by the Flowable Process API query endpoint.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableTask {

    private String id;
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
    private String tenantId;
    private String formKey;
    private String parentTaskId;
    private String executionId;
    private String processInstanceId;
    private String processDefinitionId;
}
