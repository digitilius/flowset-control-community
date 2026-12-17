/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment.impl;

import io.flowset.control.service.deployment.CreatedDeployment;
import org.camunda.bpm.engine.repository.CaseDefinition;
import org.camunda.bpm.engine.repository.DecisionDefinition;
import org.camunda.bpm.engine.repository.DeploymentWithDefinitions;
import org.camunda.bpm.engine.repository.ProcessDefinition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CreatedDeploymentMappingTest {

    @Test
    @DisplayName("Camunda deployment result is copied into the engine-agnostic result")
    void givenCamundaResult_whenMap_thenIdsAndTimeCopied() {
        Date deploymentTime = new Date();
        ProcessDefinition process = mock(ProcessDefinition.class);
        when(process.getId()).thenReturn("contract:1:1");
        DecisionDefinition decision = mock(DecisionDefinition.class);
        when(decision.getId()).thenReturn("discount:1:2");
        CaseDefinition caseDefinition = mock(CaseDefinition.class);
        when(caseDefinition.getId()).thenReturn("claim:1:3");

        DeploymentWithDefinitions deployment = mock(DeploymentWithDefinitions.class);
        when(deployment.getId()).thenReturn("deployment-1");
        when(deployment.getName()).thenReturn("Contract");
        when(deployment.getDeploymentTime()).thenReturn(deploymentTime);
        when(deployment.getDeployedProcessDefinitions()).thenReturn(List.of(process));
        when(deployment.getDeployedDecisionDefinitions()).thenReturn(List.of(decision));
        when(deployment.getDeployedCaseDefinitions()).thenReturn(List.of(caseDefinition));

        CreatedDeployment created = new Camunda7DeploymentServiceImpl(null, null, null, null, null)
                .toCreatedDeployment(deployment);

        assertThat(created.getId()).isEqualTo("deployment-1");
        assertThat(created.getName()).isEqualTo("Contract");
        assertThat(created.getDeploymentTime()).isEqualTo(deploymentTime.toInstant());
        assertThat(created.getDeployedProcessDefinitions()).containsExactly("contract:1:1");
        assertThat(created.getDeployedDecisionDefinitions()).containsExactly("discount:1:2");
        assertThat(created.getDeployedCaseDefinitions()).containsExactly("claim:1:3");
    }

    @Test
    @DisplayName("Missing definition lists become empty lists")
    void givenNoDefinitions_whenMap_thenListsEmpty() {
        DeploymentWithDefinitions deployment = mock(DeploymentWithDefinitions.class);
        when(deployment.getId()).thenReturn("deployment-2");
        when(deployment.getDeploymentTime()).thenReturn(null);

        CreatedDeployment created = new Camunda7DeploymentServiceImpl(null, null, null, null, null)
                .toCreatedDeployment(deployment);

        assertThat(created.getDeploymentTime()).isNull();
        assertThat(created.getDeployedProcessDefinitions()).isEmpty();
        assertThat(created.getDeployedDecisionDefinitions()).isEmpty();
        assertThat(created.getDeployedCaseDefinitions()).isEmpty();
    }
}
