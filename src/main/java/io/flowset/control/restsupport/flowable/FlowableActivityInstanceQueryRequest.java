/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.Setter;

import java.util.Set;

/**
 * Body of the Flowable runtime activity instance query ({@code POST /query/activity-instances}).
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class FlowableActivityInstanceQueryRequest {

    private String activityInstanceId;
    private String activityId;
    private String activityName;
    private String activityType;
    private String executionId;
    private Boolean finished;
    private String processInstanceId;
    private Set<String> processInstanceIds;
    private String processDefinitionId;
    private String tenantId;
}
