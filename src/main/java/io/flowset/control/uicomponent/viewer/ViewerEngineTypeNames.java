/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.uicomponent.viewer;

import io.flowset.control.entity.engine.EngineType;
import org.jspecify.annotations.Nullable;

/**
 * Maps Flowset {@link EngineType} values to engine identifiers understood by flowset-ui-kit viewers.
 */
public final class ViewerEngineTypeNames {

    private ViewerEngineTypeNames() {
    }

    @Nullable
    public static String forViewer(@Nullable EngineType engineType) {
        return engineType != null ? engineType.name() : null;
    }
}