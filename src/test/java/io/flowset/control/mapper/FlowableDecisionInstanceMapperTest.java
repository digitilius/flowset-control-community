/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.decisioninstance.HistoricDecisionInstanceShortData;
import io.flowset.control.entity.decisioninstance.HistoricDecisionInputInstanceShortData;
import io.flowset.control.entity.decisioninstance.HistoricDecisionOutputInstanceShortData;
import io.flowset.control.restsupport.flowable.FlowableDecisionAuditData;
import io.flowset.control.restsupport.flowable.FlowableHistoricDecisionExecution;
import io.jmix.core.Metadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableDecisionInstanceMapperTest {

    private FlowableDecisionInstanceMapper mapper;

    @BeforeEach
    void setUp() {
        Metadata metadata = mock(Metadata.class);
        when(metadata.create(HistoricDecisionInstanceShortData.class))
                .thenAnswer(invocation -> new HistoricDecisionInstanceShortData());
        when(metadata.create(HistoricDecisionInputInstanceShortData.class))
                .thenAnswer(invocation -> new HistoricDecisionInputInstanceShortData());
        when(metadata.create(HistoricDecisionOutputInstanceShortData.class))
                .thenAnswer(invocation -> new HistoricDecisionOutputInstanceShortData());
        FlowableTaskMapper taskMapper = new FlowableTaskMapperImpl();
        mapper = new FlowableDecisionInstanceMapper();
        mapper.metadata = metadata;
        mapper.flowableTaskMapper = taskMapper;
    }

    @Test
    @DisplayName("Historic execution fields map per plan section 4.2")
    void givenExecution_whenToDecisionInstance_thenFieldsMapped() {
        FlowableHistoricDecisionExecution execution = execution();

        HistoricDecisionInstanceShortData result = mapper.toDecisionInstance(execution);

        assertThat(result.getId()).isEqualTo("exec-1");
        assertThat(result.getDecisionInstanceId()).isEqualTo("exec-1");
        assertThat(result.getDecisionDefinitionId()).isEqualTo("credit-check:1:abc");
        assertThat(result.getDecisionDefinitionKey()).isEqualTo("credit-check");
        assertThat(result.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(result.getActivityId()).isEqualTo("task-approve");
        assertThat(result.getProcessDefinitionId()).isNull();
        assertThat(result.getProcessDefinitionKey()).isNull();
        assertThat(result.getEvaluationTime()).isEqualTo(OffsetDateTime.parse("2024-06-01T10:15:30+00:00"));
        assertThat(result.getInputs()).isNull();
        assertThat(result.getOutputs()).isNull();
    }

    @Test
    @DisplayName("Execution without process instance leaves processInstanceId null")
    void givenDirectExecution_whenToDecisionInstance_thenProcessInstanceNull() {
        FlowableHistoricDecisionExecution execution = execution();
        execution.setInstanceId("");
        execution.setActivityId(null);

        HistoricDecisionInstanceShortData result = mapper.toDecisionInstance(execution);

        assertThat(result.getProcessInstanceId()).isNull();
        assertThat(result.getActivityId()).isNull();
    }

    @Test
    @DisplayName("Audit data maps inputs and outputs with clause ids for highlighting")
    void givenAudit_whenToDecisionInstance_thenInputsAndOutputsMapped() {
        FlowableDecisionAuditData audit = new FlowableDecisionAuditData();
        audit.setInputVariables(Map.of("score", 750));
        audit.setInputVariableTypes(Map.of("score", "number"));
        audit.setDecisionResult(List.of(Map.of("approved", true, "tier", "gold")));
        audit.setDecisionResultTypes(Map.of("approved", "boolean", "tier", "string"));
        FlowableDecisionAuditData.FlowableRuleExecution rule = new FlowableDecisionAuditData.FlowableRuleExecution();
        rule.setValid(true);
        FlowableDecisionAuditData.FlowableRuleResult approved = new FlowableDecisionAuditData.FlowableRuleResult();
        approved.setId("output-approved");
        approved.setResult(true);
        FlowableDecisionAuditData.FlowableRuleResult tier = new FlowableDecisionAuditData.FlowableRuleResult();
        tier.setId("output-tier");
        tier.setResult("gold");
        rule.setConclusionResults(List.of(approved, tier));
        audit.setRuleExecutions(Map.of("1", rule));
        audit.setFailed(false);

        HistoricDecisionInstanceShortData result = mapper.toDecisionInstance(execution(), audit);

        assertThat(result.getInputs()).singleElement().satisfies(input -> {
            assertThat(input.getClauseName()).isEqualTo("score");
            assertThat(input.getTypeName()).isEqualTo("number");
            assertThat(input.getValue()).isEqualTo(750);
        });
        assertThat(result.getOutputs()).hasSize(2);
        assertThat(result.getOutputs().get(0).getClauseName()).isEqualTo("approved");
        assertThat(result.getOutputs().get(0).getClauseId()).isEqualTo("output-approved");
        assertThat(result.getOutputs().get(0).getRuleId()).isNull();
        assertThat(result.getOutputs().get(1).getClauseName()).isEqualTo("tier");
        assertThat(result.getOutputs().get(1).getClauseId()).isEqualTo("output-tier");
    }

    @Test
    @DisplayName("Failed execution audit still maps outputs when present")
    void givenFailedAudit_whenToDecisionInstance_thenOutputsMapped() {
        FlowableDecisionAuditData audit = new FlowableDecisionAuditData();
        audit.setFailed(true);
        audit.setDecisionResult(List.of(Map.of("approved", false)));
        audit.setDecisionResultTypes(Map.of("approved", "boolean"));

        HistoricDecisionInstanceShortData result = mapper.toDecisionInstance(execution(), audit);

        assertThat(result.getOutputs()).singleElement()
                .satisfies(output -> assertThat(output.getValue()).isEqualTo(false));
    }

    private static FlowableHistoricDecisionExecution execution() {
        FlowableHistoricDecisionExecution execution = new FlowableHistoricDecisionExecution();
        execution.setId("exec-1");
        execution.setDecisionDefinitionId("credit-check:1:abc");
        execution.setDecisionKey("credit-check");
        execution.setDecisionVersion("1");
        execution.setStartTime("2024-06-01T10:15:30+0000");
        execution.setInstanceId("pi-1");
        execution.setActivityId("task-approve");
        execution.setTenantId("");
        return execution;
    }
}