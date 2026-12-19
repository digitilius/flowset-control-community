/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.action;

import io.flowset.control.entity.cmmn.CaseDefinitionData;
import io.jmix.flowui.action.ActionType;

@ActionType(ViewCaseDefinitionAction.ID)
public class ViewCaseDefinitionAction extends ViewEntityDetailAction<ViewCaseDefinitionAction> {

    public static final String ID = "control_viewCaseDefinition";

    public ViewCaseDefinitionAction() {
        super(ID, CaseDefinitionData.class);
    }

    public ViewCaseDefinitionAction(String id) {
        super(id, CaseDefinitionData.class);
    }
}