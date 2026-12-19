/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.caseinstance;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.orderedlayout.FlexLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import io.flowset.control.action.CopyComponentValueToClipboardAction;
import io.flowset.control.action.ViewCaseDefinitionAction;
import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.jmix.flowui.component.textfield.TypedTextField;
import io.jmix.flowui.fragment.Fragment;
import io.jmix.flowui.fragment.FragmentDescriptor;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.model.InstanceContainer;
import io.jmix.flowui.view.*;
import org.springframework.beans.factory.annotation.Autowired;

import static io.jmix.flowui.component.UiComponentUtils.getCurrentView;

@FragmentDescriptor("case-instance-general-panel-fragment.xml")
public class CaseInstanceGeneralPanelFragment extends Fragment<FlexLayout> {

    @ViewComponent
    protected MessageBundle messageBundle;
    @ViewComponent
    protected InstanceContainer<CaseInstanceData> caseInstanceDc;
    @ViewComponent
    protected VerticalLayout upperPanel;
    @ViewComponent
    protected JmixButton infoBtn;
    @ViewComponent
    protected ViewCaseDefinitionAction viewCaseDefinitionAction;
    @ViewComponent
    protected CopyComponentValueToClipboardAction copyCaseInstanceIdAction;
    @ViewComponent
    protected TypedTextField<String> caseInstanceIdField;
    @Subscribe(target = Target.HOST_CONTROLLER)
    public void onHostInit(final View.InitEvent event) {
        copyCaseInstanceIdAction.setTarget(caseInstanceIdField);
    }

    @Subscribe(id = "caseInstanceDc", target = Target.DATA_CONTAINER)
    public void onCaseInstanceDcItemChange(final InstanceContainer.ItemChangeEvent<CaseInstanceData> event) {
        CaseInstanceData item = event.getItem();
        if (item == null) {
            return;
        }
        viewCaseDefinitionAction.setEntityId(item.getCaseDefinitionId());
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
            infoBtn.setTitle(messageBundle.getMessage("hideCaseInstanceInformation"));
        } else {
            infoBtn.removeThemeVariants(ButtonVariant.LUMO_PRIMARY);
            infoBtn.setTitle(messageBundle.getMessage("viewCaseInstanceInformation"));
        }
    }

}