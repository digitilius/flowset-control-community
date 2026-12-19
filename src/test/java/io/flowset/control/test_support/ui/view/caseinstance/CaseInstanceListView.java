/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.test_support.ui.view.caseinstance;

import io.jmix.masquerade.TestView;
import io.jmix.masquerade.component.DataGrid;
import io.jmix.masquerade.sys.View;
import lombok.Getter;

import static io.jmix.masquerade.Masquerade.$j;

@Getter
@TestView(id = "bpm_CaseInstance.list")
public class CaseInstanceListView extends View<CaseInstanceListView> {

    public DataGrid getCaseInstancesGrid() {
        return $j(DataGrid.class, "caseInstancesGrid");
    }
}