/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.processinstance.ProcessInstanceData;
import io.flowset.control.entity.processinstance.RuntimeProcessInstanceData;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableHistoricProcessInstance;
import io.flowset.control.restsupport.flowable.FlowableProcessInstance;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

@Mapper(componentModel = "spring")
public abstract class FlowableProcessInstanceMapper {

    @Mapping(target = "id", expression = "java(source.getId())")
    @Mapping(target = "instanceId", expression = "java(source.getId())")
    @Mapping(target = "businessKey", expression = "java(source.getBusinessKey())")
    @Mapping(target = "processDefinitionId", expression = "java(source.getProcessDefinitionId())")
    @Mapping(target = "suspended", expression = "java(Boolean.TRUE.equals(source.getSuspended()))")
    @Mapping(target = "hasIncidents", constant = "false")
    public abstract RuntimeProcessInstanceData toRuntimeProcessInstanceData(FlowableProcessInstance source);

    @Mapping(target = "id", expression = "java(source.getId())")
    @Mapping(target = "instanceId", expression = "java(source.getId())")
    @Mapping(target = "businessKey", expression = "java(source.getBusinessKey())")
    @Mapping(target = "processDefinitionId", expression = "java(source.getProcessDefinitionId())")
    @Mapping(target = "processDefinitionKey", expression = "java(definitionKey(source.getProcessDefinitionId()))")
    @Mapping(target = "processDefinitionVersion", expression = "java(definitionVersion(source.getProcessDefinitionId()))")
    @Mapping(target = "processDefinitionName", expression = "java(source.getProcessDefinitionName())")
    @Mapping(target = "superProcessInstanceId", expression = "java(source.getSuperProcessInstanceId())")
    @Mapping(target = "tenantId", expression = "java(source.getTenantId())")
    @Mapping(target = "startTime", expression = "java(parseDateTime(source.getStartTime()))")
    @Mapping(target = "suspended", expression = "java(Boolean.TRUE.equals(source.getSuspended()))")
    @Mapping(target = "complete", expression = "java(Boolean.TRUE.equals(source.getCompleted()) || Boolean.TRUE.equals(source.getEnded()))")
    @Mapping(target = "hasIncidents", constant = "false")
    @Mapping(target = "deleteReason", ignore = true)
    @Mapping(target = "endTime", ignore = true)
    @Mapping(target = "rootProcessInstanceId", ignore = true)
    @Mapping(target = "internallyTerminated", constant = "false")
    @Mapping(target = "externallyTerminated", constant = "false")
    public abstract ProcessInstanceData toProcessInstanceData(FlowableProcessInstance source);

    @Mapping(target = "id", expression = "java(source.getId())")
    @Mapping(target = "instanceId", expression = "java(source.getId())")
    @Mapping(target = "businessKey", expression = "java(source.getBusinessKey())")
    @Mapping(target = "processDefinitionId", expression = "java(source.getProcessDefinitionId())")
    @Mapping(target = "processDefinitionKey", expression = "java(definitionKey(source.getProcessDefinitionId()))")
    @Mapping(target = "processDefinitionVersion", expression = "java(definitionVersion(source.getProcessDefinitionId()))")
    @Mapping(target = "processDefinitionName", expression = "java(source.getProcessDefinitionName())")
    @Mapping(target = "superProcessInstanceId", expression = "java(source.getSuperProcessInstanceId())")
    @Mapping(target = "tenantId", expression = "java(source.getTenantId())")
    @Mapping(target = "deleteReason", expression = "java(source.getDeleteReason())")
    @Mapping(target = "startTime", expression = "java(parseDateTime(source.getStartTime()))")
    @Mapping(target = "endTime", expression = "java(parseDateTime(source.getEndTime()))")
    @Mapping(target = "suspended", ignore = true)
    @Mapping(target = "complete", expression = "java(isComplete(source))")
    @Mapping(target = "hasIncidents", constant = "false")
    @Mapping(target = "rootProcessInstanceId", ignore = true)
    @Mapping(target = "internallyTerminated", constant = "false")
    @Mapping(target = "externallyTerminated", constant = "false")
    public abstract ProcessInstanceData mapHistoricProcessInstance(FlowableHistoricProcessInstance source);

    public ProcessInstanceData toProcessInstanceData(FlowableHistoricProcessInstance source, boolean suspended) {
        ProcessInstanceData data = mapHistoricProcessInstance(source);
        if (data == null) {
            return null;
        }
        data.setSuspended(suspended);
        return data;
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
        ParsedDefinitionId parsed = parseDefinitionId(definitionId);
        return parsed != null ? parsed.key() : null;
    }

    /**
     * Derives the process definition version from a Flowable definition id, or {@code null} when it cannot be parsed.
     */
    @Nullable
    public Integer definitionVersion(@Nullable String definitionId) {
        ParsedDefinitionId parsed = parseDefinitionId(definitionId);
        return parsed != null ? parsed.version() : null;
    }

    protected boolean isComplete(FlowableHistoricProcessInstance source) {
        String state = source.getState();
        if (StringUtils.equalsIgnoreCase("completed", state)
                || StringUtils.equalsIgnoreCase("cancelled", state)) {
            return true;
        }
        if (StringUtils.equalsIgnoreCase("running", state)) {
            return false;
        }
        return parseDateTime(source.getEndTime()) != null;
    }

    @Nullable
    protected ParsedDefinitionId parseDefinitionId(@Nullable String definitionId) {
        if (StringUtils.isBlank(definitionId)) {
            return null;
        }
        String[] parts = definitionId.split(":", -1);
        if (parts.length < 3) {
            return null;
        }
        int versionPartIndex = parts.length - 2;
        int version;
        try {
            version = Integer.parseInt(parts[versionPartIndex]);
        } catch (NumberFormatException e) {
            return null;
        }
        String key = String.join(":", java.util.Arrays.copyOf(parts, versionPartIndex));
        return key.isEmpty() ? null : new ParsedDefinitionId(key, version);
    }

    protected record ParsedDefinitionId(String key, Integer version) {
    }
}
