/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.processinstance.ProcessInstanceData;
import io.flowset.control.entity.processinstance.ProcessInstanceState;
import io.flowset.control.restsupport.flowable.FlowableHistoricProcessInstance;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class FlowableHistoricProcessInstanceMapperTest {

    private FlowableProcessInstanceMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new FlowableProcessInstanceMapperImpl();
    }

    @Test
    @DisplayName("Running row maps core fields, UTC dates, definition key/version and active state")
    void givenHistoricRunningRow_whenMap_thenCoreFieldsDatesDefinitionDerivationAndStateMapped() {
        FlowableHistoricProcessInstance source = historic("invoice:3:abc");
        source.setBusinessKey("INV-42");
        source.setProcessDefinitionName("Invoice approval");
        source.setSuperProcessInstanceId("parent-1");
        source.setTenantId("tenant-a");
        source.setDeleteReason("cancelled by user");
        source.setStartTime("2024-01-01T10:00:00+02:00");
        source.setState("running");

        ProcessInstanceData result = mapper.toProcessInstanceData(source, false);

        assertThat(result.getId()).isEqualTo("instance-1");
        assertThat(result.getInstanceId()).isEqualTo("instance-1");
        assertThat(result.getBusinessKey()).isEqualTo("INV-42");
        assertThat(result.getProcessDefinitionId()).isEqualTo("invoice:3:abc");
        assertThat(result.getProcessDefinitionKey()).isEqualTo("invoice");
        assertThat(result.getProcessDefinitionVersion()).isEqualTo(3);
        assertThat(result.getProcessDefinitionName()).isEqualTo("Invoice approval");
        assertThat(result.getSuperProcessInstanceId()).isEqualTo("parent-1");
        assertThat(result.getRootProcessInstanceId()).isNull();
        assertThat(result.getTenantId()).isEqualTo("tenant-a");
        assertThat(result.getDeleteReason()).isEqualTo("cancelled by user");
        assertThat(result.getStartTime()).isEqualTo(OffsetDateTime.of(2024, 1, 1, 8, 0, 0, 0, ZoneOffset.UTC));
        assertThat(result.getEndTime()).isNull();
        assertThat(result.getComplete()).isFalse();
        assertThat(result.getSuspended()).isFalse();
        assertThat(result.getHasIncidents()).isFalse();
        assertThat(result.getInternallyTerminated()).isFalse();
        assertThat(result.getExternallyTerminated()).isFalse();
        assertThat(result.getState()).isEqualTo(ProcessInstanceState.ACTIVE);

        ProcessInstanceData suspended = mapper.toProcessInstanceData(source, true);
        assertThat(suspended.getSuspended()).isTrue();
        assertThat(suspended.getState()).isEqualTo(ProcessInstanceState.SUSPENDED);
    }

    @Test
    @DisplayName("Dates with numeric and colon offsets are normalized to UTC")
    void givenHistoricDatesWithOffsets_whenMap_thenNormalizedToUtc() {
        FlowableHistoricProcessInstance source = historic("invoice:1:abc");
        source.setStartTime("2024-01-01T10:00:00+0200");
        source.setEndTime("2024-01-01T12:30:15.123Z");

        ProcessInstanceData result = mapper.mapHistoricProcessInstance(source);

        assertThat(result.getStartTime()).isEqualTo(OffsetDateTime.of(2024, 1, 1, 8, 0, 0, 0, ZoneOffset.UTC));
        assertThat(result.getEndTime())
                .isEqualTo(OffsetDateTime.of(2024, 1, 1, 12, 30, 15, 123_000_000, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("Completed row maps to complete and COMPLETED state")
    void givenHistoricCompletedRow_whenMap_thenCompleteTrueAndStateCompleted() {
        FlowableHistoricProcessInstance source = historic("invoice:1:abc");
        source.setState("completed");
        source.setEndTime("2024-01-01T12:00:00Z");

        ProcessInstanceData result = mapper.toProcessInstanceData(source, false);

        assertThat(result.getComplete()).isTrue();
        assertThat(result.getSuspended()).isFalse();
        assertThat(result.getState()).isEqualTo(ProcessInstanceState.COMPLETED);
    }

    @Test
    @DisplayName("Cancelled row maps to complete and COMPLETED while preserving deleteReason")
    void givenHistoricCancelledRow_whenMap_thenCompleteTrueStateCompletedAndDeleteReasonPreserved() {
        FlowableHistoricProcessInstance source = historic("invoice:1:abc");
        source.setState("cancelled");
        source.setDeleteReason("terminated by API");
        source.setEndTime("2024-01-01T12:00:00Z");

        ProcessInstanceData result = mapper.toProcessInstanceData(source, false);

        assertThat(result.getComplete()).isTrue();
        assertThat(result.getSuspended()).isFalse();
        assertThat(result.getState()).isEqualTo(ProcessInstanceState.COMPLETED);
        assertThat(result.getDeleteReason()).isEqualTo("terminated by API");
        assertThat(result.getInternallyTerminated()).isFalse();
        assertThat(result.getExternallyTerminated()).isFalse();
    }

    @Test
    @DisplayName("Unparseable definition ids leave key/version null and preserve definition id")
    void givenHistoricRowWithUnexpectedDefinitionId_whenMap_thenKeyAndVersionNullAndProcessDefinitionIdPreserved() {
        for (String definitionId : new String[]{
                "550e8400-e29b-41d4-a716-446655440000",
                "invoice:bad:abc",
                "invoice:3",
                null}) {
            FlowableHistoricProcessInstance source = historic(definitionId);

            ProcessInstanceData result = mapper.mapHistoricProcessInstance(source);

            assertThat(result.getProcessDefinitionId()).isEqualTo(definitionId);
            assertThat(result.getProcessDefinitionKey()).isNull();
            assertThat(result.getProcessDefinitionVersion()).isNull();
        }
    }

    @Test
    @DisplayName("Keys containing colons are parsed from the right")
    void givenDefinitionIdWithColonInKey_whenMap_thenKeyKeepsColonsAndVersionParsedFromRight() {
        FlowableHistoricProcessInstance source = historic("finance:invoice:3:abc");

        ProcessInstanceData result = mapper.mapHistoricProcessInstance(source);

        assertThat(result.getProcessDefinitionKey()).isEqualTo("finance:invoice");
        assertThat(result.getProcessDefinitionVersion()).isEqualTo(3);
    }

    @Test
    @DisplayName("Null or blank dates map to null and running row is not complete")
    void givenHistoricRowWithNullDates_whenMap_thenStartAndEndTimeNull() {
        FlowableHistoricProcessInstance source = historic("invoice:1:abc");
        source.setStartTime(" ");
        source.setEndTime(null);
        source.setState("running");

        ProcessInstanceData result = mapper.mapHistoricProcessInstance(source);

        assertThat(result.getStartTime()).isNull();
        assertThat(result.getEndTime()).isNull();
        assertThat(result.getComplete()).isFalse();
    }

    @Test
    @DisplayName("Null state with an end time is inferred as complete")
    void givenHistoricStateNullAndEndTimePresent_whenMap_thenCompleteInferred() {
        FlowableHistoricProcessInstance source = historic("invoice:1:abc");
        source.setState(null);
        source.setEndTime("2024-01-01T12:00:00Z");

        ProcessInstanceData result = mapper.mapHistoricProcessInstance(source);

        assertThat(result.getComplete()).isTrue();
        assertThat(result.getState()).isEqualTo(ProcessInstanceState.COMPLETED);
    }

    @Test
    @DisplayName("Null state without an end time is inferred as running")
    void givenHistoricStateNullAndNoEndTime_whenMap_thenNotComplete() {
        FlowableHistoricProcessInstance source = historic("invoice:1:abc");
        source.setState(null);
        source.setEndTime(null);

        ProcessInstanceData result = mapper.mapHistoricProcessInstance(source);

        assertThat(result.getComplete()).isFalse();
        assertThat(result.getState()).isEqualTo(ProcessInstanceState.ACTIVE);
    }

    private static FlowableHistoricProcessInstance historic(String definitionId) {
        FlowableHistoricProcessInstance source = new FlowableHistoricProcessInstance();
        source.setId("instance-1");
        source.setProcessDefinitionId(definitionId);
        return source;
    }
}
