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

    /**
     * ui-kit treats Flowable 8 as {@code JMIX_BPM_3} for BPMN/DMN overlays (decision tasks, called processes).
     */
    public static final String FLOWABLE_UI_KIT = "JMIX_BPM_3";

    private ViewerEngineTypeNames() {
    }

    @Nullable
    public static String forViewer(@Nullable EngineType engineType) {
        if (engineType == null) {
            return null;
        }
        if (engineType == EngineType.FLOWABLE) {
            return FLOWABLE_UI_KIT;
        }
        return engineType.name();
    }
}