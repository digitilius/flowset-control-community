/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.incident.IncidentData;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableJobResponse;
import io.jmix.core.Metadata;
import org.apache.commons.lang3.StringUtils;
import org.camunda.bpm.engine.runtime.Incident;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * Maps Flowable deadletter {@link FlowableJobResponse} rows to runtime {@link IncidentData}.
 */
@Component
public class FlowableIncidentMapper {

    private final Metadata metadata;

    public FlowableIncidentMapper(Metadata metadata) {
        this.metadata = metadata;
    }

    public IncidentData toIncidentData(FlowableJobResponse source) {
        if (source == null) {
            return null;
        }
        String jobId = source.getId();
        IncidentData target = metadata.create(IncidentData.class);
        target.setId(jobId);
        target.setIncidentId(jobId);
        target.setConfiguration(jobId);
        target.setType(Incident.FAILED_JOB_HANDLER_TYPE);
        target.setMessage(source.getExceptionMessage());
        target.setProcessInstanceId(source.getProcessInstanceId());
        target.setProcessDefinitionId(source.getProcessDefinitionId());
        target.setExecutionId(source.getExecutionId());
        String elementId = source.getElementId();
        target.setActivityId(elementId);
        target.setFailedActivityId(elementId);
        target.setTimestamp(resolveTimestamp(source));
        target.setCauseIncidentId(jobId);
        target.setRootCauseIncidentId(jobId);
        return target;
    }

    @Nullable
    protected OffsetDateTime resolveTimestamp(FlowableJobResponse source) {
        OffsetDateTime createTime = parseDateTime(source.getCreateTime());
        if (createTime != null) {
            return createTime;
        }
        return parseDateTime(source.getDueDate());
    }

    @Nullable
    protected OffsetDateTime parseDateTime(@Nullable String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value, FlowableDateFormats.OFFSET_DATE_TIME);
        } catch (DateTimeParseException ex) {
            try {
                return OffsetDateTime.parse(value).withOffsetSameInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException ignored) {
                return null;
            }
        }
    }
}