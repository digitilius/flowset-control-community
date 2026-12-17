/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.entity.variable;

import org.jspecify.annotations.Nullable;

/**
 * Variable types of the Flowable Process API. Identifiers are the lowercase names Flowable sends in {@code RestVariable}.
 * Binary and serializable values are not inlined: the response points at them with {@code valueUrl}.
 */
public enum FlowableVariableType implements ProcessVariableType {

    STRING("string", true),
    SHORT("short", true),
    INTEGER("integer", true),
    LONG("long", true),
    DOUBLE("double", true),
    BOOLEAN("boolean", true),
    DATE("date", true),
    INSTANT("instant", true),
    LOCAL_DATE("localDate", true),
    LOCAL_DATE_TIME("localDateTime", true),
    JSON("json", false),
    BINARY("binary", false),
    SERIALIZABLE("serializable", false);

    private final String id;
    private final boolean primitive;

    FlowableVariableType(String id, boolean primitive) {
        this.id = id;
        this.primitive = primitive;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public boolean isPrimitive() {
        return primitive;
    }

    /**
     * @return {@code true} if the value is loaded and saved as raw bytes ({@code valueUrl}), not as a JSON value
     */
    public boolean isBinary() {
        return this == BINARY || this == SERIALIZABLE;
    }

    @Nullable
    public static FlowableVariableType fromId(String id) {
        if (id == null) {
            return null;
        }
        for (FlowableVariableType type : FlowableVariableType.values()) {
            if (type.id.equals(id)) {
                return type;
            }
        }
        return null;
    }
}
