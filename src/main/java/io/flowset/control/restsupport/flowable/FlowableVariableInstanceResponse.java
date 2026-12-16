/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One variable instance returned by the Flowable variable instance query endpoints ({@code /query/variable-instances}
 * and {@code /query/historic-variable-instances}).
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableVariableInstanceResponse {

    private String id;
    private String processInstanceId;
    private String taskId;
    private String executionId;
    private FlowableRestVariable variable;
}
