/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One historic process instance returned by the Flowable Process API.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableHistoricProcessInstance {

    private String id;
    private String url;
    private String name;
    private String businessKey;
    private String businessStatus;
    private String processDefinitionId;
    private String processDefinitionUrl;
    private String processDefinitionName;
    private String processDefinitionDescription;
    private String startTime;
    private String endTime;
    private Long durationInMillis;
    private String startUserId;
    private String endUserId;
    private String state;
    private String startActivityId;
    private String endActivityId;
    private String deleteReason;
    private String superProcessInstanceId;
    private String tenantId;
}
