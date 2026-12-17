/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.variable;

import io.flowset.control.entity.variable.FlowableVariableType;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.restsupport.flowable.FlowableRestVariable;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;

/**
 * Maps UI {@link VariableInstanceData} rows to Flowable REST variables for JSON create/start requests.
 */
public final class FlowableVariableUtils {

    private FlowableVariableUtils() {
    }

    public static List<FlowableRestVariable> createRestVariables(@Nullable Collection<VariableInstanceData> variables) {
        if (variables == null || variables.isEmpty()) {
            return List.of();
        }
        List<FlowableRestVariable> result = new ArrayList<>(variables.size());
        for (VariableInstanceData variable : variables) {
            if (variable == null) {
                continue;
            }
            result.add(createRestVariable(variable));
        }
        return result;
    }

    public static FlowableRestVariable createRestVariable(VariableInstanceData variable) {
        String name = variable.getName();
        if (StringUtils.isBlank(name)) {
            throw new IllegalArgumentException("Variable name must not be blank");
        }

        String typeId = variable.getType();
        FlowableVariableType knownType = FlowableVariableType.fromId(typeId);
        if (knownType != null && knownType.isBinary()) {
            throw new IllegalArgumentException(
                    "Cannot start a process with binary or serializable variable '" + name + "'");
        }

        FlowableRestVariable rest = new FlowableRestVariable();
        rest.setName(name);
        if (knownType != null) {
            rest.setType(knownType.getId());
            rest.setValue(formatPrimitiveValue(knownType, variable.getValue()));
        } else if (StringUtils.isNotBlank(typeId)) {
            rest.setType(typeId);
            rest.setValue(variable.getValue());
        } else {
            rest.setType(FlowableVariableType.STRING.getId());
            Object value = variable.getValue();
            rest.setValue(value != null ? value.toString() : null);
        }
        return rest;
    }

    @Nullable
    protected static Object formatPrimitiveValue(FlowableVariableType type, @Nullable Object value) {
        if (value == null) {
            return null;
        }
        if (type == FlowableVariableType.DATE && value instanceof Date date) {
            return date.toInstant().toString();
        }
        return value;
    }
}