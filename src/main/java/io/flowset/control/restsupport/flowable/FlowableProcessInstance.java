/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One runtime process instance returned by the Flowable Process API query endpoint.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableProcessInstance {

    private String id;
    private String url;
    private String name;
    private String businessKey;
    private String businessStatus;
    private Boolean suspended;
    private Boolean ended;
    private Boolean completed;
    private String processDefinitionId;
    private String processDefinitionUrl;
    private String processDefinitionName;
    private String processDefinitionDescription;
    private String activityId;
    private String startUserId;
    private String startTime;
    private String superProcessInstanceId;
    private String tenantId;
}
