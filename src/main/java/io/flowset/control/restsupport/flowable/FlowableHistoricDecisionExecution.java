/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One historic decision execution from {@code GET /dmn-history/historic-decision-executions}.
 * {@link #decisionVersion} is returned as a string by Flowable.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableHistoricDecisionExecution {

    private String id;
    private String url;
    private String decisionDefinitionId;
    private String decisionKey;
    private String decisionName;
    private String decisionVersion;
    private String deploymentId;
    private String startTime;
    private String endTime;
    private String instanceId;
    private String executionId;
    private String activityId;
    private String scopeType;
    private String tenantId;
    private Boolean failed;
}