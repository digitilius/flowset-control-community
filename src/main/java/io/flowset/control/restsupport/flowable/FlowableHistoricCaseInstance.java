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
 * One historic case instance from {@code GET /cmmn-history/historic-case-instances}.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableHistoricCaseInstance {

    private String id;
    private String url;
    private String name;
    private String businessKey;
    private String businessStatus;
    private String caseDefinitionId;
    private String caseDefinitionUrl;
    private String caseDefinitionName;
    private String caseDefinitionDescription;
    private String startTime;
    private String endTime;
    private String startUserId;
    private String endUserId;
    private String state;
    private String tenantId;
    private List<FlowableRestVariable> variables;
}