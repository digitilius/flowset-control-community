/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.activity.ActivityInstanceTreeItem;
import io.flowset.control.entity.activity.ActivityShortData;
import io.flowset.control.entity.activity.HistoricActivityInstanceData;
import io.flowset.control.entity.activity.ProcessActivityStatistics;
import io.flowset.control.restsupport.flowable.FlowableHistoricActivityInstance;
import io.jmix.core.Metadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableActivityMapperTest {

    private FlowableActivityMapper mapper;

    @BeforeEach
    void setUp() {
        Metadata metadata = mock(Metadata.class);
        when(metadata.create(HistoricActivityInstanceData.class))
                .thenAnswer(invocation -> new HistoricActivityInstanceData());
        when(metadata.create(ActivityShortData.class)).thenAnswer(invocation -> new ActivityShortData());
        when(metadata.create(ActivityInstanceTreeItem.class))
                .thenAnswer(invocation -> new ActivityInstanceTreeItem());
        when(metadata.create(ProcessActivityStatistics.class))
                .thenAnswer(invocation -> new ProcessActivityStatistics());
        mapper = new FlowableActivityMapperImpl();
        mapper.metadata = metadata;
    }

    @Test
    @DisplayName("Historic activity fields map with id as id and activityInstanceId, UTC dates and null Camunda-only flags")
    void givenHistoricActivity_whenToHistoricActivityData_thenAllFieldsMapped() {
        FlowableHistoricActivityInstance source = new FlowableHistoricActivityInstance();
        source.setId("act-1");
        source.setActivityId("approveTask");
        source.setActivityName("Approve invoice");
        source.setActivityType("userTask");
        source.setProcessDefinitionId("invoice:3:abc");
        source.setProcessInstanceId("pi-1");
        source.setExecutionId("exec-1");
        source.setTaskId("task-1");
        source.setCalledProcessInstanceId("called-1");
        source.setAssignee("kermit");
        source.setStartTime("2024-01-01T12:00:00+02:00");
        source.setEndTime("2024-01-01T14:00:00+0000");
        source.setDurationInMillis(7200000L);
        source.setTenantId("tenant-a");

        HistoricActivityInstanceData result = mapper.toHistoricActivityData(source);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("act-1");
        assertThat(result.getActivityInstanceId()).isEqualTo("act-1");
        assertThat(result.getActivityId()).isEqualTo("approveTask");
        assertThat(result.getActivityName()).isEqualTo("Approve invoice");
        assertThat(result.getActivityType()).isEqualTo("userTask");
        assertThat(result.getProcessDefinitionId()).isEqualTo("invoice:3:abc");
        assertThat(result.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(result.getExecutionId()).isEqualTo("exec-1");
        assertThat(result.getTaskId()).isEqualTo("task-1");
        assertThat(result.getCalledProcessInstanceId()).isEqualTo("called-1");
        assertThat(result.getAssignee()).isEqualTo("kermit");
        assertThat(result.getDurationInMillis()).isEqualTo(7200000L);
        assertThat(result.getStartTime())
                .isEqualTo(OffsetDateTime.of(2024, 1, 1, 10, 0, 0, 0, ZoneOffset.UTC));
        assertThat(result.getEndTime())
                .isEqualTo(OffsetDateTime.of(2024, 1, 1, 14, 0, 0, 0, ZoneOffset.UTC));
        assertThat(result.getCancelled()).isNull();
        assertThat(result.getCompleteScope()).isNull();
    }

    @Test
    @DisplayName("Offset dates normalize to the same instant in UTC with supported fractional seconds")
    void givenOffsetDates_whenParseDateTime_thenNormalizedToUtc() {
        assertThat(mapper.parseDateTime("2024-05-01T08:30:15.123+0000"))
                .isEqualTo(OffsetDateTime.of(2024, 5, 1, 8, 30, 15, 123_000_000, ZoneOffset.UTC));
        assertThat(mapper.parseDateTime("2024-05-01T14:30:15+05:30"))
                .isEqualTo(OffsetDateTime.of(2024, 5, 1, 9, 0, 15, 0, ZoneOffset.UTC));
        assertThat(mapper.parseDateTime(null)).isNull();
        assertThat(mapper.parseDateTime(" ")).isNull();
        assertThat(mapper.parseDateTime("not-a-date")).isNull();
    }

    @Test
    @DisplayName("Short activity maps internalId from Flowable id, ignores entity id and copies activity fields")
    void givenHistoricActivity_whenToActivityShortData_thenFieldsMapped() {
        FlowableHistoricActivityInstance source = new FlowableHistoricActivityInstance();
        source.setId("act-1");
        source.setActivityId("approveTask");
        source.setActivityName("Approve invoice");
        source.setActivityType("userTask");
        source.setCalledProcessInstanceId("called-1");

        ActivityShortData result = mapper.toActivityShortData(source);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isNull();
        assertThat(result.getInternalId()).isEqualTo("act-1");
        assertThat(result.getActivityId()).isEqualTo("approveTask");
        assertThat(result.getActivityName()).isEqualTo("Approve invoice");
        assertThat(result.getActivityType()).isEqualTo("userTask");
        assertThat(result.getCalledProcessInstanceId()).isEqualTo("called-1");
    }

    @Test
    @DisplayName("Tree item maps activity instance id and execution ids, transition is false and parent is unset")
    void givenHistoricActivity_whenToTreeItem_thenFieldsMapped() {
        FlowableHistoricActivityInstance source = new FlowableHistoricActivityInstance();
        source.setId("act-1");
        source.setActivityId("approveTask");
        source.setActivityName("Approve invoice");
        source.setActivityType("userTask");
        source.setProcessInstanceId("pi-1");
        source.setProcessDefinitionId("invoice:1:abc");
        source.setExecutionId("exec-1");

        ActivityInstanceTreeItem result = mapper.toTreeItem(source);

        assertThat(result).isNotNull();
        assertThat(result.getActivityInstanceId()).isEqualTo("act-1");
        assertThat(result.getActivityId()).isEqualTo("approveTask");
        assertThat(result.getActivityName()).isEqualTo("Approve invoice");
        assertThat(result.getActivityType()).isEqualTo("userTask");
        assertThat(result.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(result.getProcessDefinitionId()).isEqualTo("invoice:1:abc");
        assertThat(result.getExecutionIds()).containsExactly("exec-1");
        assertThat(result.getTransition()).isFalse();
        assertThat(result.getParentActivityInstance()).isNull();

        source.setExecutionId(" ");
        assertThat(mapper.toTreeItem(source).getExecutionIds()).isEmpty();
    }

    @Test
    @DisplayName("Root tree item has null parent and activity instance id, process instance as activity id and false transition")
    void givenProcessInstance_whenCreateRootTreeItem_thenRootFieldsSet() {
        ActivityInstanceTreeItem root = mapper.createRootTreeItem("pi-1", "invoice:1:abc");

        assertThat(root.getParentActivityInstance()).isNull();
        assertThat(root.getActivityInstanceId()).isNull();
        assertThat(root.getActivityId()).isEqualTo("pi-1");
        assertThat(root.getActivityName()).isEqualTo("invoice:1:abc");
        assertThat(root.getActivityType()).isEqualTo("processDefinition");
        assertThat(root.getExecutionIds()).containsExactly("pi-1");
        assertThat(root.getTransition()).isFalse();
    }

    @Test
    @DisplayName("Statistics have activity id, instance count, zero failed jobs and empty incidents")
    void givenCount_whenCreateStatistics_thenDefaultsSet() {
        ProcessActivityStatistics statistics = mapper.createStatistics("approveTask", 3);

        assertThat(statistics.getActivityId()).isEqualTo("approveTask");
        assertThat(statistics.getInstanceCount()).isEqualTo(3);
        assertThat(statistics.getFailedJobCount()).isZero();
        assertThat(statistics.getIncidents()).isEmpty();
    }

    @Test
    @DisplayName("Null source maps to null")
    void givenNullSource_whenMap_thenNull() {
        assertThat(mapper.toHistoricActivityData(null)).isNull();
        assertThat(mapper.toActivityShortData(null)).isNull();
        assertThat(mapper.toTreeItem(null)).isNull();
    }
}
