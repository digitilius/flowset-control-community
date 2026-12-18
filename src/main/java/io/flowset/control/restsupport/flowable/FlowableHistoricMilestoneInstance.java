/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One historic milestone from {@code GET /cmmn-history/historic-milestone-instances}.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableHistoricMilestoneInstance {

    private String id;
    private String name;
    private String elementId;
    private String timestamp;
    private String caseInstanceId;
    private String caseDefinitionId;
    private String url;
}