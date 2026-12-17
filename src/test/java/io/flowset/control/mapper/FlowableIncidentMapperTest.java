/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.incident.IncidentData;
import io.flowset.control.restsupport.flowable.FlowableJobResponse;
import io.jmix.core.Metadata;
import org.camunda.bpm.engine.runtime.Incident;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableIncidentMapperTest {

    private FlowableIncidentMapper mapper;

    @BeforeEach
    void setUp() {
        Metadata metadata = mock(Metadata.class);
        when(metadata.create(IncidentData.class)).thenAnswer(invocation -> new IncidentData());
        mapper = new FlowableIncidentMapper(metadata);
    }

    @Test
    @DisplayName("Deadletter job maps to runtime incident with failedJob type and job id configuration")
    void givenDeadletterJob_whenMap_thenIncidentFieldsSet() {
        FlowableJobResponse source = job("inc-1", "pi-1", "pd-key:1:abc", "exec-1", "taskA",
                "2026-01-02T10:15:30.000+00:00", null, "boom");

        IncidentData result = mapper.toIncidentData(source);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("inc-1");
        assertThat(result.getIncidentId()).isEqualTo("inc-1");
        assertThat(result.getConfiguration()).isEqualTo("inc-1");
        assertThat(result.getType()).isEqualTo(Incident.FAILED_JOB_HANDLER_TYPE);
        assertThat(result.isJobFailed()).isTrue();
        assertThat(result.getMessage()).isEqualTo("boom");
        assertThat(result.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(result.getProcessDefinitionId()).isEqualTo("pd-key:1:abc");
        assertThat(result.getExecutionId()).isEqualTo("exec-1");
        assertThat(result.getActivityId()).isEqualTo("taskA");
        assertThat(result.getFailedActivityId()).isEqualTo("taskA");
        assertThat(result.getTimestamp()).isNotNull();
        assertThat(result.getTimestamp().toString()).startsWith("2026-01-02T10:15:30");
        assertThat(result.getCauseIncidentId()).isEqualTo("inc-1");
        assertThat(result.getRootCauseIncidentId()).isEqualTo("inc-1");
    }

    @Test
    @DisplayName("createTime missing falls back to dueDate for incident timestamp")
    void givenDueDateOnly_whenMap_thenTimestampFromDueDate() {
        FlowableJobResponse source = job("inc-2", "pi", "pd", null, null,
                null, "2026-03-04T08:00:00.000+00:00", "err");

        IncidentData result = mapper.toIncidentData(source);

        assertThat(result.getTimestamp()).isNotNull();
        assertThat(result.getTimestamp().toString()).startsWith("2026-03-04T08:00");
    }

    private static FlowableJobResponse job(String id, String pi, String pd, String exec, String elementId,
                                           String createTime, String dueDate, String message) {
        FlowableJobResponse job = new FlowableJobResponse();
        job.setId(id);
        job.setProcessInstanceId(pi);
        job.setProcessDefinitionId(pd);
        job.setExecutionId(exec);
        job.setElementId(elementId);
        job.setCreateTime(createTime);
        job.setDueDate(dueDate);
        job.setExceptionMessage(message);
        return job;
    }
}