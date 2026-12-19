/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.casedefinition.detail;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.orderedlayout.FlexLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.QueryParameters;
import io.flowset.control.action.CopyComponentValueToClipboardAction;
import io.flowset.control.entity.cmmn.CaseDefinitionData;
import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.flowset.control.entity.cmmn.CmmnDeploymentData;
import io.flowset.control.entity.engine.EngineType;
import io.flowset.control.service.cmmn.CaseDefinitionService;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.view.caseinstance.CaseInstanceListView;
import io.flowset.control.view.startcase.StartCaseView;
import io.jmix.flowui.DialogWindows;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.component.textfield.TypedTextField;
import io.jmix.flowui.fragment.Fragment;
import io.jmix.flowui.fragment.FragmentDescriptor;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.model.InstanceContainer;
import io.jmix.flowui.view.MessageBundle;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.Target;
import io.jmix.flowui.view.View;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.StandardOutcome;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static io.jmix.flowui.component.UiComponentUtils.getCurrentView;

@FragmentDescriptor("general-panel-fragment.xml")
public class GeneralPanelFragment extends Fragment<FlexLayout> {

    @ViewComponent
    protected MessageBundle messageBundle;
    @Autowired
    protected CaseDefinitionService caseDefinitionService;
    @Autowired
    protected EngineService engineService;
    @Autowired
    protected DialogWindows dialogWindows;
    @Autowired
    protected ViewNavigators viewNavigators;

    @ViewComponent
    protected InstanceContainer<CaseDefinitionData> caseDefinitionDc;
    @ViewComponent
    protected VerticalLayout upperPanel;
    @ViewComponent
    protected JmixButton infoBtn;
    @ViewComponent
    protected JmixButton startCaseBtn;
    @ViewComponent
    protected TypedTextField<String> keyField;
    @ViewComponent
    protected TypedTextField<String> idField;
    @ViewComponent
    protected CopyComponentValueToClipboardAction copyIdAction;
    @ViewComponent
    protected CopyComponentValueToClipboardAction copyKeyAction;
    @ViewComponent
    protected InstanceContainer<CmmnDeploymentData> cmmnDeploymentDc;
    @ViewComponent
    protected TypedTextField<String> deploymentTimeField;

    @Subscribe(target = Target.HOST_CONTROLLER)
    public void onHostBeforeShow(View.BeforeShowEvent event) {
        copyIdAction.setTarget(idField);
        copyKeyAction.setTarget(keyField);
        startCaseBtn.setVisible(supportsStartCase());
    }

    public void refresh() {
        initCmmnDeploymentData();
    }

    @Subscribe("infoBtn")
    protected void onInfoButtonClick(ClickEvent<Button> event) {
        boolean active = upperPanel.hasClassName("active");
        if (active) {
            upperPanel.removeClassName("active");
        } else {
            upperPanel.addClassName("active");
        }

        if (upperPanel.hasClassName("active")) {
            infoBtn.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
            infoBtn.setTitle(messageBundle.getMessage("hideCaseInformation.title"));
        } else {
            infoBtn.removeThemeVariants(ButtonVariant.LUMO_PRIMARY);
            infoBtn.setTitle(messageBundle.getMessage("viewCaseInformation.title"));
        }
    }

    @Subscribe("startCaseBtn")
    protected void onStartCaseBtnClick(final ClickEvent<JmixButton> event) {
        dialogWindows.detail(getCurrentView(), CaseDefinitionData.class)
                .withViewClass(StartCaseView.class)
                .editEntity(caseDefinitionDc.getItem())
                .withAfterCloseListener(closeEvent -> {
                    if (closeEvent.closedWith(StandardOutcome.SAVE)) {
                        StartCaseView view = (StartCaseView) closeEvent.getView();
                        CaseInstanceData started = view.getStartedCaseInstance();
                        if (started != null) {
                            navigateToCaseInstances(started.getCaseInstanceId());
                        }
                    }
                })
                .open();
    }

    protected void navigateToCaseInstances(String caseInstanceId) {
        viewNavigators.view(getCurrentView(), CaseInstanceListView.class)
                .withQueryParameters(QueryParameters.of("caseInstanceId", caseInstanceId))
                .navigate();
    }

    protected boolean supportsStartCase() {
        EngineType engineType = engineService.getSelectedEngineType();
        return engineType != null && engineType.supportsCmmnCaseInstanceActions();
    }

    protected void initCmmnDeploymentData() {
        String deploymentId = caseDefinitionDc.getItem().getDeploymentId();
        CmmnDeploymentData deployment = loadCmmnDeployment(deploymentId);
        if (deployment != null) {
            cmmnDeploymentDc.setItem(deployment);
        }
    }

    @Nullable
    protected CmmnDeploymentData loadCmmnDeployment(String deploymentId) {
        return caseDefinitionService.getCmmnDeployment(deploymentId);
    }
}