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
 * Body for {@code POST /cmmn-runtime/case-instances}. Only one of {@link #caseDefinitionId} or
 * {@link #caseDefinitionKey} should be set.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableCaseInstanceCreateRequest {

    private String caseDefinitionId;
    private String caseDefinitionKey;
    private String name;
    private String businessKey;
    private String tenantId;
    private String overrideDefinitionTenantId;
    private List<FlowableRestVariable> variables;
    private boolean returnVariables;
}