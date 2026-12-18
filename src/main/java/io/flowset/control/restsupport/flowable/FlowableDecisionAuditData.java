/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Map;

/**
 * Audit payload from {@code GET /dmn-history/historic-decision-executions/{id}/auditdata}.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableDecisionAuditData {

    private Map<String, Object> inputVariables;
    private Map<String, String> inputVariableTypes;
    private List<Map<String, Object>> decisionResult;
    private Map<String, String> decisionResultTypes;
    private Map<String, FlowableRuleExecution> ruleExecutions;
    private String hitPolicy;
    private Boolean failed;
    private String exceptionMessage;

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FlowableRuleExecution {

        private Boolean valid;
        private List<FlowableRuleResult> conditionResults;
        private List<FlowableRuleResult> conclusionResults;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FlowableRuleResult {

        private String id;
        private Object result;
    }
}