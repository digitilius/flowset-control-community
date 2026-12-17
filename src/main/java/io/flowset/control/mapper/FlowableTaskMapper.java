/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.UserTaskData;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableHistoricTaskInstance;
import io.flowset.control.restsupport.flowable.FlowableTask;
import io.jmix.core.Metadata;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Arrays;

@Mapper(componentModel = "spring")
public abstract class FlowableTaskMapper {

    @Autowired
    protected Metadata metadata;

    @Mapping(target = "id", expression = "java(source.getId())")
    @Mapping(target = "taskId", expression = "java(source.getId())")
    @Mapping(target = "taskDefinitionKey", expression = "java(source.getTaskDefinitionKey())")
    @Mapping(target = "formKey", expression = "java(source.getFormKey())")
    @Mapping(target = "caseDefinitionId", ignore = true)
    @Mapping(target = "caseExecutionId", ignore = true)
    @Mapping(target = "processDefinitionId", expression = "java(source.getProcessDefinitionId())")
    @Mapping(target = "processDefinitionKey", expression = "java(definitionKey(source.getProcessDefinitionId()))")
    @Mapping(target = "processInstanceId", expression = "java(source.getProcessInstanceId())")
    @Mapping(target = "processExecutionId", ignore = true)
    @Mapping(target = "name", expression = "java(source.getName())")
    @Mapping(target = "description", expression = "java(source.getDescription())")
    @Mapping(target = "priority", expression = "java(source.getPriority())")
    @Mapping(target = "assignee", expression = "java(source.getAssignee())")
    @Mapping(target = "owner", expression = "java(source.getOwner())")
    @Mapping(target = "parentTaskId", expression = "java(source.getParentTaskId())")
    @Mapping(target = "caseInstanceId", ignore = true)
    @Mapping(target = "suspended", expression = "java(Boolean.TRUE.equals(source.getSuspended()))")
    @Mapping(target = "startTime", ignore = true)
    @Mapping(target = "createTime", expression = "java(parseDateTime(source.getCreateTime()))")
    @Mapping(target = "dueDate", expression = "java(parseDateTime(source.getDueDate()))")
    @Mapping(target = "followUpDate", ignore = true)
    @Mapping(target = "tenantId", expression = "java(source.getTenantId())")
    @Mapping(target = "delegationState", expression = "java(source.getDelegationState())")
    @Mapping(target = "lastUpdateDate", ignore = true)
    @Mapping(target = "endTime", ignore = true)
    @Mapping(target = "executionId", expression = "java(source.getExecutionId())")
    @Mapping(target = "caseDefinitionKey", ignore = true)
    @Mapping(target = "activityInstanceId", ignore = true)
    @Mapping(target = "deleteReason", ignore = true)
    @Mapping(target = "duration", ignore = true)
    @Mapping(target = "removalTime", ignore = true)
    @Mapping(target = "rootProcessInstanceId", ignore = true)
    public abstract UserTaskData toRuntimeTaskData(FlowableTask source);

    @Mapping(target = "id", expression = "java(source.getId())")
    @Mapping(target = "taskId", expression = "java(source.getId())")
    @Mapping(target = "taskDefinitionKey", expression = "java(source.getTaskDefinitionKey())")
    @Mapping(target = "formKey", expression = "java(source.getFormKey())")
    @Mapping(target = "caseDefinitionId", ignore = true)
    @Mapping(target = "caseExecutionId", ignore = true)
    @Mapping(target = "processDefinitionId", expression = "java(source.getProcessDefinitionId())")
    @Mapping(target = "processDefinitionKey", expression = "java(definitionKey(source.getProcessDefinitionId()))")
    @Mapping(target = "processInstanceId", expression = "java(source.getProcessInstanceId())")
    @Mapping(target = "processExecutionId", ignore = true)
    @Mapping(target = "name", expression = "java(source.getName())")
    @Mapping(target = "description", expression = "java(source.getDescription())")
    @Mapping(target = "priority", expression = "java(source.getPriority())")
    @Mapping(target = "assignee", expression = "java(source.getAssignee())")
    @Mapping(target = "owner", expression = "java(source.getOwner())")
    @Mapping(target = "parentTaskId", expression = "java(source.getParentTaskId())")
    @Mapping(target = "caseInstanceId", ignore = true)
    @Mapping(target = "suspended", ignore = true)
    @Mapping(target = "startTime", expression = "java(parseDateTime(source.getStartTime()))")
    @Mapping(target = "createTime", expression = "java(parseDateTime(source.getStartTime()))")
    @Mapping(target = "dueDate", expression = "java(parseDateTime(source.getDueDate()))")
    @Mapping(target = "followUpDate", ignore = true)
    @Mapping(target = "tenantId", expression = "java(source.getTenantId())")
    @Mapping(target = "delegationState", ignore = true)
    @Mapping(target = "lastUpdateDate", ignore = true)
    @Mapping(target = "endTime", expression = "java(parseDateTime(source.getEndTime()))")
    @Mapping(target = "executionId", expression = "java(source.getExecutionId())")
    @Mapping(target = "caseDefinitionKey", ignore = true)
    @Mapping(target = "activityInstanceId", ignore = true)
    @Mapping(target = "deleteReason", expression = "java(source.getDeleteReason())")
    @Mapping(target = "duration", expression = "java(source.getDurationInMillis())")
    @Mapping(target = "removalTime", ignore = true)
    @Mapping(target = "rootProcessInstanceId", ignore = true)
    public abstract UserTaskData toHistoricTaskData(FlowableHistoricTaskInstance source);

    protected UserTaskData targetClassFactory() {
        return metadata.create(UserTaskData.class);
    }

    @Nullable
    public OffsetDateTime parseDateTime(@Nullable String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value, FlowableDateFormats.OFFSET_DATE_TIME)
                    .withOffsetSameInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * Derives the process definition key from a Flowable definition id parsed from the right:
     * {@code key:version:nextId}. With {@code [key, version, nextId]} the second-to-last part is the version and
     * everything before it joined with {@code ':'} is the key, so keys may contain colons. Any other shape yields
     * {@code null} without throwing.
     */
    @Nullable
    public String definitionKey(@Nullable String definitionId) {
        if (StringUtils.isBlank(definitionId)) {
            return null;
        }
        String[] parts = definitionId.split(":", -1);
        if (parts.length < 3) {
            return null;
        }
        int versionPartIndex = parts.length - 2;
        try {
            Integer.parseInt(parts[versionPartIndex]);
        } catch (NumberFormatException e) {
            return null;
        }
        String key = String.join(":", Arrays.copyOf(parts, versionPartIndex));
        return key.isEmpty() ? null : key;
    }
}
