/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * Body of {@code POST /runtime/process-instances}. {@code tenantId} must not be sent with
 * {@code processDefinitionId}; the definition's tenant applies automatically.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableProcessInstanceCreateRequest {

    private String processDefinitionId;
    private String businessKey;
    private List<FlowableRestVariable> variables;
}