/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One execution returned by the Flowable execution query.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableExecution {

    private String id;
    private String parentId;
    private String superExecutionId;
    private String processInstanceId;
    private Boolean suspended;
    private String activityId;
    private String tenantId;
}
