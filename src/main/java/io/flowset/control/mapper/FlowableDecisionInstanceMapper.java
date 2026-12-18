/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.decisioninstance.HistoricDecisionInputInstanceShortData;
import io.flowset.control.entity.decisioninstance.HistoricDecisionInstanceShortData;
import io.flowset.control.entity.decisioninstance.HistoricDecisionOutputInstanceShortData;
import io.flowset.control.restsupport.flowable.FlowableDecisionAuditData;
import io.flowset.control.restsupport.flowable.FlowableHistoricDecisionExecution;
import io.jmix.core.Metadata;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Maps Flowable DMN historic decision executions (and optional audit payloads) to Flowset decision instance entities.
 */
@Component("control_FlowableDecisionInstanceMapper")
public class FlowableDecisionInstanceMapper {

    @Autowired
    protected Metadata metadata;

    @Autowired
    protected FlowableTaskMapper flowableTaskMapper;

    public HistoricDecisionInstanceShortData toDecisionInstance(FlowableHistoricDecisionExecution execution) {
        return toDecisionInstance(execution, null);
    }

    public HistoricDecisionInstanceShortData toDecisionInstance(FlowableHistoricDecisionExecution execution,
                                                                @Nullable FlowableDecisionAuditData audit) {
        HistoricDecisionInstanceShortData target = metadata.create(HistoricDecisionInstanceShortData.class);
        target.setId(execution.getId());
        target.setDecisionInstanceId(execution.getId());
        target.setDecisionDefinitionId(execution.getDecisionDefinitionId());
        target.setDecisionDefinitionKey(execution.getDecisionKey());
        target.setEvaluationTime(flowableTaskMapper.parseDateTime(execution.getStartTime()));
        target.setProcessInstanceId(blankToNull(execution.getInstanceId()));
        target.setActivityId(execution.getActivityId());
        target.setProcessDefinitionId(null);
        target.setProcessDefinitionKey(null);
        target.setActivityInstanceId(null);
        if (audit != null) {
            target.setInputs(mapInputs(execution.getId(), audit));
            target.setOutputs(mapOutputs(execution.getId(), audit));
        }
        return target;
    }

    protected List<HistoricDecisionInputInstanceShortData> mapInputs(String decisionInstanceId,
                                                                     FlowableDecisionAuditData audit) {
        Map<String, Object> variables = audit.getInputVariables();
        if (variables == null || variables.isEmpty()) {
            return List.of();
        }
        Map<String, String> types = audit.getInputVariableTypes() != null
                ? audit.getInputVariableTypes()
                : Map.of();
        List<HistoricDecisionInputInstanceShortData> inputs = new ArrayList<>();
        List<Map.Entry<String, Object>> sortedVariables = new ArrayList<>(variables.entrySet());
        sortedVariables.sort(Comparator.comparing(Map.Entry::getKey));
        for (Map.Entry<String, Object> entry : sortedVariables) {
            HistoricDecisionInputInstanceShortData input = metadata.create(HistoricDecisionInputInstanceShortData.class);
            input.setId(decisionInstanceId + ":in:" + entry.getKey());
            input.setDecisionInputInstanceId(input.getId());
            input.setDecisionInstanceId(decisionInstanceId);
            input.setClauseName(entry.getKey());
            input.setTypeName(types.get(entry.getKey()));
            input.setValue(entry.getValue());
            inputs.add(input);
        }
        return inputs;
    }

    protected List<HistoricDecisionOutputInstanceShortData> mapOutputs(String decisionInstanceId,
                                                                       FlowableDecisionAuditData audit) {
        List<Map<String, Object>> decisionResults = audit.getDecisionResult();
        if (decisionResults == null || decisionResults.isEmpty()) {
            return List.of();
        }
        Map<String, String> types = audit.getDecisionResultTypes() != null
                ? audit.getDecisionResultTypes()
                : Map.of();
        List<FlowableDecisionAuditData.FlowableRuleResult> conclusions = validConclusionResults(audit);
        List<HistoricDecisionOutputInstanceShortData> outputs = new ArrayList<>();
        int conclusionIndex = 0;
        int rowIndex = 0;
        for (Map<String, Object> row : decisionResults) {
            if (row == null) {
                rowIndex++;
                continue;
            }
            List<Map.Entry<String, Object>> sortedOutputs = new ArrayList<>(row.entrySet());
            sortedOutputs.sort(Comparator.comparing(Map.Entry::getKey));
            for (Map.Entry<String, Object> entry : sortedOutputs) {
                HistoricDecisionOutputInstanceShortData output =
                        metadata.create(HistoricDecisionOutputInstanceShortData.class);
                String suffix = rowIndex + ":" + entry.getKey();
                output.setId(decisionInstanceId + ":out:" + suffix);
                output.setDecisionOutputInstanceId(output.getId());
                output.setDecisionInstanceId(decisionInstanceId);
                output.setClauseName(entry.getKey());
                output.setTypeName(types.get(entry.getKey()));
                output.setValue(entry.getValue());
                output.setRuleId(null);
                output.setClauseId(resolveClauseId(conclusions, conclusionIndex, entry.getValue()));
                conclusionIndex++;
                outputs.add(output);
            }
            rowIndex++;
        }
        return outputs;
    }

    @Nullable
    protected String resolveClauseId(List<FlowableDecisionAuditData.FlowableRuleResult> conclusions,
                                       int conclusionIndex,
                                       @Nullable Object value) {
        if (conclusionIndex < conclusions.size()) {
            return conclusions.get(conclusionIndex).getId();
        }
        return conclusions.stream()
                .filter(result -> Objects.equals(result.getResult(), value))
                .map(FlowableDecisionAuditData.FlowableRuleResult::getId)
                .findFirst()
                .orElse(null);
    }

    protected List<FlowableDecisionAuditData.FlowableRuleResult> validConclusionResults(
            FlowableDecisionAuditData audit) {
        Map<String, FlowableDecisionAuditData.FlowableRuleExecution> ruleExecutions = audit.getRuleExecutions();
        if (ruleExecutions == null || ruleExecutions.isEmpty()) {
            return List.of();
        }
        Map<String, FlowableDecisionAuditData.FlowableRuleResult> ordered = new LinkedHashMap<>();
        List<String> keys = ruleExecutions.keySet().stream().sorted(this::compareRuleKeys).toList();
        for (String key : keys) {
            FlowableDecisionAuditData.FlowableRuleExecution execution = ruleExecutions.get(key);
            if (execution == null || !Boolean.TRUE.equals(execution.getValid())
                    || execution.getConclusionResults() == null) {
                continue;
            }
            for (FlowableDecisionAuditData.FlowableRuleResult conclusion : execution.getConclusionResults()) {
                if (conclusion != null && conclusion.getId() != null) {
                    ordered.putIfAbsent(conclusion.getId(), conclusion);
                }
            }
        }
        return new ArrayList<>(ordered.values());
    }

    protected int compareRuleKeys(String left, String right) {
        try {
            return Integer.compare(Integer.parseInt(left), Integer.parseInt(right));
        } catch (NumberFormatException ignored) {
            return left.compareTo(right);
        }
    }

    @Nullable
    protected String blankToNull(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? value : null;
    }
}