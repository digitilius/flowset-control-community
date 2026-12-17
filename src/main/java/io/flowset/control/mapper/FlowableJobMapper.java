/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.job.JobData;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableJobResponse;
import io.jmix.core.Metadata;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * Maps Flowable management {@link FlowableJobResponse} rows to {@link JobData}.
 */
@Component
public class FlowableJobMapper {

    private final Metadata metadata;

    public FlowableJobMapper(Metadata metadata) {
        this.metadata = metadata;
    }

    public JobData toJobData(FlowableJobResponse source, boolean suspended) {
        if (source == null) {
            return null;
        }
        JobData target = metadata.create(JobData.class);
        target.setId(source.getId());
        target.setJobId(source.getId());
        target.setRetries(source.getRetries());
        target.setExceptionMessage(source.getExceptionMessage());
        target.setProcessInstanceId(source.getProcessInstanceId());
        target.setProcessDefinitionId(source.getProcessDefinitionId());
        target.setExecutionId(source.getExecutionId());
        target.setFailedActivityId(source.getElementId());
        target.setDueDate(parseDateTime(source.getDueDate()));
        target.setCreateTime(parseDateTime(source.getCreateTime()));
        target.setSuspended(suspended);
        target.setTenantId(source.getTenantId());
        return target;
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