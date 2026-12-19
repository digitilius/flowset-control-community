/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.entity.cmmn;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.jspecify.annotations.Nullable;

public enum CaseInstanceState implements EnumClass<String> {

    ACTIVE("ACTIVE"),
    COMPLETED("COMPLETED"),
    TERMINATED("TERMINATED");

    private final String id;

    CaseInstanceState(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static CaseInstanceState fromId(String id) {
        for (CaseInstanceState state : CaseInstanceState.values()) {
            if (state.getId().equals(id)) {
                return state;
            }
        }
        return null;
    }
}