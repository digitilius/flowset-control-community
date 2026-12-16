/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.UserTaskData;
import io.flowset.control.restsupport.flowable.FlowableHistoricTaskInstance;
import io.flowset.control.restsupport.flowable.FlowableTask;
import io.jmix.core.Metadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableTaskMapperTest {

    private FlowableTaskMapper mapper;

    @BeforeEach
    void setUp() {
        Metadata metadata = mock(Metadata.class);
        when(metadata.create(UserTaskData.class)).thenAnswer(invocation -> new UserTaskData());
        mapper = new FlowableTaskMapperImpl();
        mapper.metadata = metadata;
    }

    @Test
    @DisplayName("Runtime response fields are mapped, dates normalized to UTC and definition key parsed from the right")
    void givenRuntimeTask_whenMap_thenAllRuntimeFieldsMapped() {
        FlowableTask source = new FlowableTask();
        source.setId("task-1");
        source.setProcessDefinitionId("invoice:approval:3:abc");
        source.setProcessInstanceId("pi-1");
        source.setExecutionId("exec-1");
        source.setName("Approve invoice");
        source.setDescription("Approve the invoice");
        source.setPriority(50);
        source.setAssignee("kermit");
        source.setOwner("fozzie");
        source.setParentTaskId("parent-1");
        source.setTaskDefinitionKey("approveTask");
        source.setFormKey("form-1");
        source.setDelegationState("pending");
        source.setTenantId("tenant-a");
        source.setSuspended(true);
        source.setCreateTime("2024-01-01T12:00:00+02:00");
        source.setDueDate("2024-01-02T10:00:00+0000");

        UserTaskData result = mapper.toRuntimeTaskData(source);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("task-1");
        assertThat(result.getTaskId()).isEqualTo("task-1");
        assertThat(result.getProcessDefinitionId()).isEqualTo("invoice:approval:3:abc");
        assertThat(result.getProcessDefinitionKey()).isEqualTo("invoice:approval");
        assertThat(result.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(result.getExecutionId()).isEqualTo("exec-1");
        assertThat(result.getName()).isEqualTo("Approve invoice");
        assertThat(result.getDescription()).isEqualTo("Approve the invoice");
        assertThat(result.getPriority()).isEqualTo(50);
        assertThat(result.getAssignee()).isEqualTo("kermit");
        assertThat(result.getOwner()).isEqualTo("fozzie");
        assertThat(result.getParentTaskId()).isEqualTo("parent-1");
        assertThat(result.getTaskDefinitionKey()).isEqualTo("approveTask");
        assertThat(result.getFormKey()).isEqualTo("form-1");
        assertThat(result.getDelegationState()).isEqualTo("pending");
        assertThat(result.getTenantId()).isEqualTo("tenant-a");
        assertThat(result.getSuspended()).isTrue();

        Instant expectedCreated = Instant.parse("2024-01-01T10:00:00Z");
        Instant expectedDue = Instant.parse("2024-01-02T10:00:00Z");
        assertThat(result.getCreateTime().toInstant()).isEqualTo(expectedCreated);
        assertThat(result.getCreateTime().getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(result.getDueDate().toInstant()).isEqualTo(expectedDue);
        assertThat(result.getDueDate().getOffset()).isEqualTo(ZoneOffset.UTC);

        assertThat(result.getStartTime()).isNull();
        assertThat(result.getEndTime()).isNull();
        assertThat(result.getDuration()).isNull();
        assertThat(result.getDeleteReason()).isNull();
        assertThat(result.getActivityInstanceId()).isNull();
        assertThat(result.getFollowUpDate()).isNull();
        assertThat(result.getLastUpdateDate()).isNull();
    }

    @Test
    @DisplayName("Created and due dates with colon and numeric offsets are normalized to UTC")
    void givenOffsetDates_whenMap_thenSameInstantInUtc() {
        FlowableTask source = new FlowableTask();
        source.setId("task-1");
        source.setSuspended(false);
        source.setCreateTime("2024-05-01T08:30:15.123+0000");
        source.setDueDate("2024-05-01T14:30:15+05:30");

        UserTaskData result = mapper.toRuntimeTaskData(source);

        assertThat(result.getCreateTime())
                .isEqualTo(OffsetDateTime.of(2024, 5, 1, 8, 30, 15, 123_000_000, ZoneOffset.UTC));
        assertThat(result.getDueDate())
                .isEqualTo(OffsetDateTime.of(2024, 5, 1, 9, 0, 15, 0, ZoneOffset.UTC));
        assertThat(result.getSuspended()).isFalse();
    }

    @Test
    @DisplayName("Null suspended flag maps to false")
    void givenNullSuspended_whenMap_thenSuspendedFalse() {
        FlowableTask source = new FlowableTask();
        source.setId("task-1");

        assertThat(mapper.toRuntimeTaskData(source).getSuspended()).isFalse();
    }

    @Test
    @DisplayName("Null, blank and invalid dates map to null")
    void givenNullBlankAndInvalidDates_whenMap_thenDatesNull() {
        FlowableTask source = new FlowableTask();
        source.setId("task-1");
        source.setCreateTime(" ");
        source.setDueDate("not-a-date");

        UserTaskData result = mapper.toRuntimeTaskData(source);

        assertThat(result.getCreateTime()).isNull();
        assertThat(result.getDueDate()).isNull();
        assertThat(mapper.parseDateTime(null)).isNull();
        assertThat(mapper.parseDateTime("")).isNull();
    }

    @Test
    @DisplayName("Malformed definition ids leave the key null without throwing")
    void givenMalformedDefinitionId_whenDefinitionKey_thenNullReturned() {
        assertThat(mapper.definitionKey("550e8400-e29b-41d4-a716-446655440000")).isNull();
        assertThat(mapper.definitionKey("invoice:bad:abc")).isNull();
        assertThat(mapper.definitionKey("invoice:3")).isNull();
        assertThat(mapper.definitionKey(":3:abc")).isNull();
        assertThat(mapper.definitionKey(" ")).isNull();
        assertThat(mapper.definitionKey(null)).isNull();
        assertThat(mapper.definitionKey("invoice:3:abc")).isEqualTo("invoice");
    }

    @Test
    @DisplayName("Null source maps to null")
    void givenNullSource_whenMap_thenNullReturned() {
        assertThat(mapper.toRuntimeTaskData(null)).isNull();
    }
    @Test
    @DisplayName("Historic response fields are mapped with startTime as createTime, UTC dates and definition key from the right")
    void givenHistoricTask_whenMap_thenAllHistoricFieldsMapped() {
        FlowableHistoricTaskInstance source = new FlowableHistoricTaskInstance();
        source.setId("task-2");
        source.setProcessDefinitionId("finance:invoice:3:abc");
        source.setProcessInstanceId("pi-2");
        source.setExecutionId("exec-2");
        source.setName("Approve payment");
        source.setDescription("Approve the payment");
        source.setPriority(75);
        source.setAssignee("kermit");
        source.setOwner("fozzie");
        source.setParentTaskId("parent-2");
        source.setTaskDefinitionKey("approvePayment");
        source.setFormKey("form-2");
        source.setTenantId("tenant-b");
        source.setDeleteReason("completed");
        source.setDurationInMillis(3600000L);
        source.setStartTime("2024-01-01T12:00:00+02:00");
        source.setEndTime("2024-01-01T14:00:00+02:00");
        source.setDueDate("2024-01-02T10:00:00+0000");

        UserTaskData result = mapper.toHistoricTaskData(source);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("task-2");
        assertThat(result.getTaskId()).isEqualTo("task-2");
        assertThat(result.getProcessDefinitionId()).isEqualTo("finance:invoice:3:abc");
        assertThat(result.getProcessDefinitionKey()).isEqualTo("finance:invoice");
        assertThat(result.getProcessInstanceId()).isEqualTo("pi-2");
        assertThat(result.getExecutionId()).isEqualTo("exec-2");
        assertThat(result.getName()).isEqualTo("Approve payment");
        assertThat(result.getDescription()).isEqualTo("Approve the payment");
        assertThat(result.getPriority()).isEqualTo(75);
        assertThat(result.getAssignee()).isEqualTo("kermit");
        assertThat(result.getOwner()).isEqualTo("fozzie");
        assertThat(result.getParentTaskId()).isEqualTo("parent-2");
        assertThat(result.getTaskDefinitionKey()).isEqualTo("approvePayment");
        assertThat(result.getFormKey()).isEqualTo("form-2");
        assertThat(result.getTenantId()).isEqualTo("tenant-b");
        assertThat(result.getDeleteReason()).isEqualTo("completed");
        assertThat(result.getDuration()).isEqualTo(3600000L);
        assertThat(result.getSuspended()).isNull();
        assertThat(result.getDelegationState()).isNull();
        assertThat(result.getActivityInstanceId()).isNull();

        Instant expectedStart = Instant.parse("2024-01-01T10:00:00Z");
        Instant expectedEnd = Instant.parse("2024-01-01T12:00:00Z");
        Instant expectedDue = Instant.parse("2024-01-02T10:00:00Z");
        assertThat(result.getStartTime().toInstant()).isEqualTo(expectedStart);
        assertThat(result.getStartTime().getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(result.getCreateTime().toInstant()).isEqualTo(expectedStart);
        assertThat(result.getCreateTime().getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(result.getEndTime().toInstant()).isEqualTo(expectedEnd);
        assertThat(result.getEndTime().getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(result.getDueDate().toInstant()).isEqualTo(expectedDue);
        assertThat(result.getDueDate().getOffset()).isEqualTo(ZoneOffset.UTC);
    }

    @Test
    @DisplayName("Historic task with null, blank and invalid dates maps dates to null")
    void givenHistoricTaskWithNullAndInvalidDates_whenMap_thenDatesNull() {
        FlowableHistoricTaskInstance source = new FlowableHistoricTaskInstance();
        source.setId("task-2");
        source.setStartTime(" ");
        source.setEndTime("not-a-date");
        source.setDueDate(null);

        UserTaskData result = mapper.toHistoricTaskData(source);

        assertThat(result.getStartTime()).isNull();
        assertThat(result.getCreateTime()).isNull();
        assertThat(result.getEndTime()).isNull();
        assertThat(result.getDueDate()).isNull();
    }

    @Test
    @DisplayName("Null historic source maps to null")
    void givenNullHistoricSource_whenMap_thenNullReturned() {
        assertThat(mapper.toHistoricTaskData(null)).isNull();
    }

}
