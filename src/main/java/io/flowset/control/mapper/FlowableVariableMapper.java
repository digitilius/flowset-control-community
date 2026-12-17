/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.variable.HistoricVariableInstanceData;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableRestVariable;
import io.flowset.control.restsupport.flowable.FlowableVariableInstanceResponse;
import io.flowset.control.service.variable.FlowableVariableIdCodec;
import io.jmix.core.Metadata;
import org.apache.commons.lang3.StringUtils;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.springframework.beans.factory.annotation.Autowired;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.Date;
import java.util.Map;
import java.util.Objects;

/**
 * Maps Flowable variable instance responses to UI entities.
 * <p>
 * The runtime entity {@code id} is the composite id from {@link FlowableVariableIdCodec}; {@code variableInstanceId}
 * keeps the real Flowable variable instance id used by the binary data endpoint. The historic entity {@code id} and
 * {@code historicVariableInstanceId} both hold the composite id so detail loading and reload are targeted lookups.
 * <p>
 * Values are normalized for the runtime editor: numeric types become the matching Java numbers, {@code date} becomes
 * {@link Date}, {@code instant}/{@code localDate}/{@code localDateTime} stay strings, {@code json} values become
 * compact JSON text, binary/serializable values stay null, unknown types (including a null type with a non-null value)
 * convert the value to String ({@code String.valueOf}, or compact JSON for maps/lists) and keep the raw type.
 */
@Mapper(componentModel = "spring")
public abstract class FlowableVariableMapper {

    protected static final String TYPE_STRING = "string";
    protected static final String TYPE_SHORT = "short";
    protected static final String TYPE_INTEGER = "integer";
    protected static final String TYPE_LONG = "long";
    protected static final String TYPE_DOUBLE = "double";
    protected static final String TYPE_BOOLEAN = "boolean";
    protected static final String TYPE_DATE = "date";
    protected static final String TYPE_INSTANT = "instant";
    protected static final String TYPE_LOCAL_DATE = "localDate";
    protected static final String TYPE_LOCAL_DATE_TIME = "localDateTime";
    protected static final String TYPE_JSON = "json";
    protected static final String TYPE_BINARY = "binary";
    protected static final String TYPE_SERIALIZABLE = "serializable";

    protected static final JsonMapper JSON_MAPPER = new JsonMapper();

    @Autowired
    protected Metadata metadata;

    @Mapping(target = "id", expression = "java(compositeId(source))")
    @Mapping(target = "variableInstanceId", expression = "java(source.getId())")
    @Mapping(target = "valueInfo", ignore = true)
    @Mapping(target = "name", expression = "java(variableName(source))")
    @Mapping(target = "type", expression = "java(variableType(source))")
    @Mapping(target = "value", expression = "java(variableValue(source))")
    @Mapping(target = "executionId", expression = "java(source.getExecutionId())")
    @Mapping(target = "activityInstanceId", ignore = true)
    @Mapping(target = "errorMessage", ignore = true)
    @Mapping(target = "local", expression = "java(isLocal(source))")
    public abstract VariableInstanceData toVariableInstanceData(FlowableVariableInstanceResponse source);

    @Mapping(target = "id", expression = "java(compositeId(source))")
    @Mapping(target = "historicVariableInstanceId", expression = "java(compositeId(source))")
    @Mapping(target = "valueInfo", ignore = true)
    @Mapping(target = "name", expression = "java(variableName(source))")
    @Mapping(target = "type", expression = "java(variableType(source))")
    @Mapping(target = "value", expression = "java(variableValue(source))")
    @Mapping(target = "processInstanceId", expression = "java(source.getProcessInstanceId())")
    @Mapping(target = "taskId", expression = "java(source.getTaskId())")
    @Mapping(target = "executionId", expression = "java(source.getExecutionId())")
    // Flowable historic variable responses have no createTime; leave it empty (null).
    @Mapping(target = "createTime", ignore = true)
    @Mapping(target = "processDefinitionKey", ignore = true)
    @Mapping(target = "processDefinitionId", ignore = true)
    @Mapping(target = "activityInstanceId", ignore = true)
    @Mapping(target = "caseDefinitionKey", ignore = true)
    @Mapping(target = "caseDefinitionId", ignore = true)
    @Mapping(target = "caseInstanceId", ignore = true)
    @Mapping(target = "caseExecutionId", ignore = true)
    @Mapping(target = "tenantId", ignore = true)
    @Mapping(target = "errorMessage", ignore = true)
    @Mapping(target = "state", ignore = true)
    @Mapping(target = "removalTime", ignore = true)
    @Mapping(target = "rootProcessInstanceId", ignore = true)
    public abstract HistoricVariableInstanceData toHistoricVariableInstanceData(
            FlowableVariableInstanceResponse source);

    protected VariableInstanceData targetClassFactory() {
        return metadata.create(VariableInstanceData.class);
    }

    protected HistoricVariableInstanceData historicTargetClassFactory() {
        return metadata.create(HistoricVariableInstanceData.class);
    }

    @Nullable
    public String compositeId(@Nullable FlowableVariableInstanceResponse source) {
        if (source == null) {
            return null;
        }
        String scopeType;
        String scopeId;
        if (source.getTaskId() != null) {
            scopeType = FlowableVariableIdCodec.SCOPE_TASK;
            scopeId = source.getTaskId();
        } else if (source.getExecutionId() != null) {
            scopeType = FlowableVariableIdCodec.SCOPE_EXECUTION;
            scopeId = source.getExecutionId();
        } else {
            scopeType = FlowableVariableIdCodec.SCOPE_PROCESS;
            scopeId = source.getProcessInstanceId();
        }
        return FlowableVariableIdCodec.encode(scopeType, scopeId, variableName(source), source.getId());
    }

    @Nullable
    public String variableName(@Nullable FlowableVariableInstanceResponse source) {
        FlowableRestVariable variable = variable(source);
        return variable != null ? variable.getName() : null;
    }

    @Nullable
    public String variableType(@Nullable FlowableVariableInstanceResponse source) {
        FlowableRestVariable variable = variable(source);
        if (variable == null) {
            return null;
        }
        String rawType = variable.getType();
        if (isBinaryType(rawType)) {
            return rawType;
        }
        if (variable.getValue() == null) {
            return null;
        }
        return rawType;
    }

    @Nullable
    public Object variableValue(@Nullable FlowableVariableInstanceResponse source) {
        FlowableRestVariable variable = variable(source);
        if (variable == null) {
            return null;
        }
        String rawType = variable.getType();
        Object rawValue = variable.getValue();
        if (isBinaryType(rawType) || rawValue == null) {
            return null;
        }
        if (rawType == null) {
            return convertUnknownValue(rawValue);
        }
        return switch (rawType) {
            case TYPE_STRING -> rawValue;
            case TYPE_INTEGER -> normalizeInteger(rawValue);
            case TYPE_SHORT -> normalizeShort(rawValue);
            case TYPE_LONG -> normalizeLong(rawValue);
            case TYPE_DOUBLE -> normalizeDouble(rawValue);
            case TYPE_BOOLEAN -> rawValue instanceof Boolean ? rawValue : String.valueOf(rawValue);
            case TYPE_DATE -> toDate(rawValue);
            case TYPE_INSTANT, TYPE_LOCAL_DATE, TYPE_LOCAL_DATE_TIME -> rawValue;
            case TYPE_JSON -> toJsonText(rawValue);
            default -> convertUnknownValue(rawValue);
        };
    }

    public boolean isLocal(@Nullable FlowableVariableInstanceResponse source) {
        if (source == null) {
            return false;
        }
        return source.getTaskId() != null
                || (source.getExecutionId() != null
                && !Objects.equals(source.getExecutionId(), source.getProcessInstanceId()));
    }

    @Nullable
    protected FlowableRestVariable variable(@Nullable FlowableVariableInstanceResponse source) {
        return source != null ? source.getVariable() : null;
    }

    protected boolean isBinaryType(@Nullable String rawType) {
        return TYPE_BINARY.equals(rawType) || TYPE_SERIALIZABLE.equals(rawType);
    }

    protected Object normalizeInteger(Object rawValue) {
        return rawValue instanceof Number number ? number.intValue() : rawValue;
    }

    protected Object normalizeShort(Object rawValue) {
        return rawValue instanceof Number number ? number.shortValue() : rawValue;
    }

    protected Object normalizeLong(Object rawValue) {
        return rawValue instanceof Number number ? number.longValue() : rawValue;
    }

    protected Object normalizeDouble(Object rawValue) {
        return rawValue instanceof Number number ? number.doubleValue() : rawValue;
    }

    @Nullable
    protected Date toDate(Object rawValue) {
        if (rawValue instanceof Date date) {
            return date;
        }
        if (!(rawValue instanceof String value) || StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return Date.from(OffsetDateTime.parse(value, FlowableDateFormats.OFFSET_DATE_TIME).toInstant());
        } catch (DateTimeParseException e) {
            try {
                return Date.from(Instant.parse(value));
            } catch (DateTimeParseException ignored) {
                return null;
            }
        }
    }

    protected Object convertUnknownValue(Object rawValue) {
        if (rawValue instanceof Map<?, ?> || rawValue instanceof Collection<?> || rawValue.getClass().isArray()) {
            return toJsonText(rawValue);
        }
        return String.valueOf(rawValue);
    }

    protected Object toJsonText(Object rawValue) {
        if (rawValue instanceof String value) {
            return value;
        }
        try {
            return JSON_MAPPER.writeValueAsString(rawValue);
        } catch (Exception e) {
            return String.valueOf(rawValue);
        }
    }
}
