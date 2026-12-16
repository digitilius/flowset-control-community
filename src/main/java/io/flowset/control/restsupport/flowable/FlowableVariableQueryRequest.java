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
 * Body of the Flowable variable instance query ({@code POST /query/variable-instances}).
 * The same JSON shape is used for runtime and historic variable queries. Flowable 8 does not support a tenant filter
 * here, so no {@code tenantId} field is sent.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class FlowableVariableQueryRequest {

    private Boolean excludeTaskVariables;
    private String taskId;
    private String executionId;
    private String processInstanceId;
    private String variableName;
    private String variableNameLike;
    private Boolean excludeLocalVariables;
}
