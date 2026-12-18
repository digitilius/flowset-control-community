/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.uicomponent.viewer;

import io.flowset.control.entity.engine.EngineType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ViewerEngineTypeNamesTest {

    @Test
    void flowableMapsToUiKitEngineName() {
        assertThat(ViewerEngineTypeNames.forViewer(EngineType.FLOWABLE))
                .isEqualTo(ViewerEngineTypeNames.FLOWABLE_UI_KIT);
    }

    @Test
    void camundaKeepsEnumName() {
        assertThat(ViewerEngineTypeNames.forViewer(EngineType.CAMUNDA_7))
                .isEqualTo("CAMUNDA_7");
    }

    @Test
    void nullEngineType() {
        assertThat(ViewerEngineTypeNames.forViewer(null)).isNull();
    }
}