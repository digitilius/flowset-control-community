/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.ui_autotest.caseinstance.list;

import io.flowset.control.test_support.AbstractUiTest;
import io.flowset.control.test_support.ui.component.JmixDialog;
import io.flowset.control.test_support.ui.view.MainView;
import io.flowset.control.test_support.ui.view.caseinstance.CaseInstanceListView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.codeborne.selenide.Condition.exist;
import static com.codeborne.selenide.Selenide.$;
import static io.flowset.control.test_support.ui.condition.ControlCondition.emptyGrid;
import static io.flowset.control.test_support.ui.condition.ControlCondition.headerCellTexts;

@DisplayName("Case instance list view with no BPM engine")
public class CaseInstanceListViewNoEngineUiTest extends AbstractUiTest {

    @Test
    @DisplayName("Opens with an empty grid and no exception dialog")
    void givenNoEngines_whenOpenCaseInstanceListView_thenEmptyGridShownWithoutErrors() {
        MainView mainView = loginAsAdmin();
        CaseInstanceListView listView = mainView.openCaseInstanceListView();
        listView.getCaseInstancesGrid().shouldBe(emptyGrid);
        $(JmixDialog.EXCEPTION_OVERLAY).shouldNot(exist);
    }

    @Test
    @DisplayName("The grid displays Id, Key, Business key, State columns")
    void givenNoEngines_whenOpenCaseInstanceListView_thenGridColumnsShown() {
        MainView mainView = loginAsAdmin();
        CaseInstanceListView listView = mainView.openCaseInstanceListView();
        listView.getCaseInstancesGrid()
                .shouldHave(headerCellTexts(List.of(
                        "Case instance id", "Case definition key", "Business key", "State")));
    }
}