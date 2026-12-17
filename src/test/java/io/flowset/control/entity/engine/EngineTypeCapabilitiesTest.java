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
        assertThat(engineType.supportsJobManagementUi()).isTrue();
        assertThat(engineType.supportsExternalTaskUi()).isTrue();
        assertThat(engineType.supportsIncidentUi()).isTrue();
        assertThat(engineType.supportsDashboardIncidentsCard()).isTrue();
        assertThat(engineType.supportsCalledElementBindingVersionUi()).isTrue();
    }

    @Test
    @DisplayName("Flowable supports BPMN writes but not Camunda-only UI")
    void givenFlowable_whenCapabilities_thenWriteWithoutCamundaFlags() {
        EngineType flowable = EngineType.FLOWABLE;

        assertThat(flowable.isCamunda7Compatible()).isFalse();
        assertThat(flowable.supportsDeploymentUpload()).isTrue();
        assertThat(flowable.supportsProcessDefinitionDelete()).isTrue();

        assertThat(flowable.supportsCamundaDeploymentDuplicateFiltering()).isFalse();
        assertThat(flowable.supportsCamundaDeploymentDeleteSkipFlags()).isFalse();
        assertThat(flowable.supportsCamundaProcessInstanceTerminateSkipFlags()).isFalse();
        assertThat(flowable.supportsDecisionDefinitionDeploy()).isFalse();
        assertThat(flowable.supportsJobManagementUi()).isFalse();
        assertThat(flowable.supportsExternalTaskUi()).isFalse();
        assertThat(flowable.supportsIncidentUi()).isFalse();
        assertThat(flowable.supportsDashboardIncidentsCard()).isFalse();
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