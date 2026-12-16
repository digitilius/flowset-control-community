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
 * Body of the Flowable historic user task query ({@code POST /query/historic-task-instances}).
 * Dates are ISO-8601 UTC strings so their serialization does not depend on the configured date format.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class FlowableHistoricTaskQueryRequest {

    private String taskId;
    private String processInstanceId;
    private String processDefinitionKey;
    private String taskDefinitionKeyLike;
    private String taskNameLike;
    private String taskAssigneeLike;
    private String taskCreatedBefore;
    private String taskCreatedAfter;
    private String tenantId;
}
