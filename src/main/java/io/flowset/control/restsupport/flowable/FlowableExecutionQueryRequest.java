/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.Setter;

/**
 * Body of the Flowable execution query ({@code POST /query/executions}).
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class FlowableExecutionQueryRequest {

    private String id;
    private String processInstanceId;
    private String activityId;
    private String parentId;
    private String processDefinitionId;
    private String processDefinitionKey;
    private String tenantId;
}
