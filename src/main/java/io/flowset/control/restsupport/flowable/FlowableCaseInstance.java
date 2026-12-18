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
 * One runtime case instance from {@code GET/POST /cmmn-runtime/case-instances}.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableCaseInstance {

    private String id;
    private String url;
    private String name;
    private String businessKey;
    private String businessStatus;
    private String startTime;
    private String startUserId;
    private String state;
    private boolean ended;
    private boolean completed;
    private String caseDefinitionId;
    private String caseDefinitionUrl;
    private String caseDefinitionName;
    private String caseDefinitionDescription;
    private String parentId;
    private String tenantId;
    private List<FlowableRestVariable> variables;
}