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
 * Body of the Flowable runtime user task query ({@code POST /query/tasks}).
 * Dates are ISO-8601 UTC strings so their serialization does not depend on the configured date format.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class FlowableTaskQueryRequest {

    private String taskId;
    private String processInstanceId;
    private String processDefinitionKey;
    private String taskDefinitionKeyLike;
    private String nameLike;
    private String assigneeLike;
    private Boolean unassigned;
    private Boolean active;
    private String createdBefore;
    private String createdAfter;
    private String tenantId;
}
