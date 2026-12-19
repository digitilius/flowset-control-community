/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.entity.engine;

import io.flowset.control.entity.batch.BatchData;
import io.flowset.control.view.batch.notification.BatchOperationNotificationSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class EngineTypeCapabilitiesTest {

    @ParameterizedTest
    @EnumSource(value = EngineType.class, names = {"CAMUNDA_7", "OPERATON", "FLUXNOVA", "CIB_SEVEN"})
    @DisplayName("Camunda 7 family supports BPMN writes and Camunda-only UI")
    void givenCamunda7Family_whenCapabilities_thenCamundaFlags(EngineType engineType) {
        assertThat(engineType.isCamunda7Compatible()).isTrue();
        assertThat(engineType.supportsDeploymentUpload()).isTrue();
        assertThat(engineType.supportsProcessDefinitionDelete()).isTrue();
        assertThat(engineType.supportsCamundaDeploymentDuplicateFiltering()).isTrue();
        assertThat(engineType.supportsCamundaDeploymentDeleteSkipFlags()).isTrue();
        assertThat(engineType.supportsCamundaProcessInstanceTerminateSkipFlags()).isTrue();
        assertThat(engineType.supportsDecisionDefinitionDeploy()).isTrue();
        assertThat(engineType.supportsDmnUi()).isTrue();
        assertThat(engineType.supportsCaseDefinitionDeploy()).isFalse();
        assertThat(engineType.supportsCmmnUi()).isFalse();
        assertThat(engineType.supportsCmmnCaseInstanceActions()).isFalse();
        assertThat(engineType.supportsJobs()).isTrue();
        assertThat(engineType.supportsJobSuspension()).isTrue();
        assertThat(engineType.supportsJobManagementUi()).isTrue();
        assertThat(engineType.supportsCustomJobRetries()).isTrue();
        assertThat(engineType.supportsExternalTaskUi()).isTrue();
        assertThat(engineType.supportsRuntimeIncidents()).isTrue();
        assertThat(engineType.supportsHistoricIncidents()).isTrue();
        assertThat(engineType.supportsIncidentUi()).isTrue();
        assertThat(engineType.supportsDashboardIncidentCard()).isTrue();
        assertThat(engineType.supportsDashboardIncidentsCard()).isTrue();
        assertThat(engineType.supportsCalledElementBindingVersionUi()).isTrue();
    }

    @Test
    @DisplayName("Flowable supports BPMN writes, jobs, runtime incidents and dashboard card but not Camunda-only UI")
    void givenFlowable_whenCapabilities_thenWriteWithoutCamundaFlags() {
        EngineType flowable = EngineType.FLOWABLE;

        assertThat(flowable.isCamunda7Compatible()).isFalse();
        assertThat(flowable.supportsDeploymentUpload()).isTrue();
        assertThat(flowable.supportsProcessDefinitionDelete()).isTrue();

        assertThat(flowable.supportsCamundaDeploymentDuplicateFiltering()).isFalse();
        assertThat(flowable.supportsCamundaDeploymentDeleteSkipFlags()).isFalse();
        assertThat(flowable.supportsCamundaProcessInstanceTerminateSkipFlags()).isFalse();
        assertThat(flowable.supportsDecisionDefinitionDeploy()).isTrue();
        assertThat(flowable.supportsDmnUi()).isTrue();
        assertThat(flowable.supportsCaseDefinitionDeploy()).isTrue();
        assertThat(flowable.supportsCmmnUi()).isTrue();
        assertThat(flowable.supportsCmmnCaseInstanceActions()).isTrue();
        assertThat(flowable.supportsJobs()).isTrue();
        assertThat(flowable.supportsJobSuspension()).isFalse();
        assertThat(flowable.supportsJobManagementUi()).isFalse();
        assertThat(flowable.supportsCustomJobRetries()).isFalse();
        assertThat(flowable.supportsExternalTaskUi()).isFalse();
        assertThat(flowable.supportsRuntimeIncidents()).isTrue();
        assertThat(flowable.supportsHistoricIncidents()).isFalse();
        assertThat(flowable.supportsIncidentUi()).isTrue();
        assertThat(flowable.supportsDashboardIncidentCard()).isTrue();
        assertThat(flowable.supportsDashboardIncidentsCard()).isTrue();
        assertThat(flowable.supportsCalledElementBindingVersionUi()).isFalse();
    }

    @Test
    @DisplayName("Bulk notification helper treats blank or missing batch as synchronous completion")
    void givenBatchData_whenIsAsyncBatchResult_thenOnlyNonBlankId() {
        assertThat(BatchOperationNotificationSupport.isAsyncBatchResult(null)).isFalse();

        BatchData emptyId = new BatchData();
        emptyId.setId("");
        assertThat(BatchOperationNotificationSupport.isAsyncBatchResult(emptyId)).isFalse();

        BatchData batch = new BatchData();
        batch.setId("batch-1");
        assertThat(BatchOperationNotificationSupport.isAsyncBatchResult(batch)).isTrue();
    }
}