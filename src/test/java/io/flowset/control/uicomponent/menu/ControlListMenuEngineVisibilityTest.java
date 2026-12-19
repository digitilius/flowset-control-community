/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.uicomponent.menu;

import io.flowset.control.entity.engine.EngineFamily;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ControlListMenuEngineVisibilityTest {

    @Test
    void dmnMenuItemsAllowedForFlowable() throws Exception {
        @SuppressWarnings("unchecked")
        Map<String, Set<EngineFamily>> allowed = readAllowedMenuItems();

        assertThat(allowed.get("decisions")).contains(EngineFamily.FLOWABLE, EngineFamily.CAMUNDA_7);
        assertThat(allowed.get("decisionInstances")).contains(EngineFamily.FLOWABLE, EngineFamily.CAMUNDA_7);
    }

    @Test
    void cmmnMenuItemsAllowedOnlyForFlowable() throws Exception {
        @SuppressWarnings("unchecked")
        Map<String, Set<EngineFamily>> allowed = readAllowedMenuItems();

        assertThat(allowed.get("caseDefinitions")).containsExactly(EngineFamily.FLOWABLE);
        assertThat(allowed.get("caseInstances")).containsExactly(EngineFamily.FLOWABLE);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Set<EngineFamily>> readAllowedMenuItems() throws Exception {
        Field field = ControlListMenu.class.getDeclaredField("ALLOWED_MENU_ITEMS_BY_ENGINE_FAMILY");
        field.setAccessible(true);
        return (Map<String, Set<EngineFamily>>) field.get(null);
    }
}