/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.test_support.ui.view.casedefinition;

import io.jmix.masquerade.TestView;
import io.jmix.masquerade.component.DataGrid;
import io.jmix.masquerade.sys.View;
import lombok.Getter;

import static io.jmix.masquerade.Masquerade.$j;

@Getter
@TestView(id = "bpm_CaseDefinition.list")
public class CaseDefinitionListView extends View<CaseDefinitionListView> {

    public DataGrid caseDefinitionsGrid;

    public DataGrid getCaseDefinitionsGrid() {
        if (caseDefinitionsGrid == null) {
            caseDefinitionsGrid = $j(DataGrid.class, "caseDefinitionsGrid");
        }
        return caseDefinitionsGrid;
    }
}