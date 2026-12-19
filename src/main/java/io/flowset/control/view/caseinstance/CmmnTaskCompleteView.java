/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.caseinstance;

import com.vaadin.flow.data.renderer.Renderer;
import com.vaadin.flow.data.renderer.TextRenderer;
import io.flowset.control.entity.cmmn.CmmnHumanTaskData;
import io.flowset.control.entity.variable.ObjectTypeInfo;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.entity.variable.VariableValueInfo;
import io.flowset.control.service.cmmn.CaseInstanceService;
import io.flowset.control.view.processvariable.VariableInstanceDataDetail;
import io.jmix.core.Metadata;
import io.jmix.flowui.DialogWindows;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.model.CollectionContainer;
import io.jmix.flowui.view.*;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Objects;

@ViewController("bpm_CmmnTaskCompleteView")
@ViewDescriptor("cmmn-task-complete-view.xml")
@DialogMode(width = "50em")
public class CmmnTaskCompleteView extends StandardView {

    @Autowired
    protected CaseInstanceService caseInstanceService;
    @ViewComponent
    protected CollectionContainer<VariableInstanceData> variablesDc;
    @Autowired
    protected Notifications notifications;
    @ViewComponent
    protected MessageBundle messageBundle;
    @Autowired
    protected DialogWindows dialogWindows;
    @ViewComponent
    protected DataGrid<VariableInstanceData> variablesGrid;
    @Autowired
    protected Metadata metadata;

    protected CmmnHumanTaskData humanTask;

    public void setHumanTask(CmmnHumanTaskData humanTask) {
        this.humanTask = humanTask;
    }

    @Supply(to = "variablesGrid.value", subject = "renderer")
    public Renderer<VariableInstanceData> variableValueRenderer() {
        return new TextRenderer<>(e -> e.getValue() != null ? e.getValue().toString() : null);
    }

    @Subscribe("completeWithoutVariablesAction")
    public void onCompleteWithoutVariablesAction(final ActionPerformedEvent event) {
        completeTask();
    }

    @Subscribe("completeWithVariablesAction")
    public void onCompleteWithVariablesAction(final ActionPerformedEvent event) {
        caseInstanceService.completeHumanTask(humanTask.getId(), variablesDc.getItems());
        notifyCompleted();
        close(StandardOutcome.SAVE);
    }

    @Subscribe("cancelAction")
    public void onCancelAction(final ActionPerformedEvent event) {
        close(StandardOutcome.DISCARD);
    }

    protected void completeTask() {
        caseInstanceService.completeHumanTask(humanTask.getId(), null);
        notifyCompleted();
        close(StandardOutcome.SAVE);
    }

    protected void notifyCompleted() {
        String taskName = StringUtils.defaultIfEmpty(humanTask.getName(), humanTask.getTaskDefinitionKey());
        notifications.create(messageBundle.formatMessage("humanTaskCompleted", taskName))
                .withType(Notifications.Type.SUCCESS)
                .show();
    }

    @Subscribe("variablesGrid.add")
    public void onVariableGridAdd(final ActionPerformedEvent event) {
        dialogWindows.detail(variablesGrid)
                .withViewClass(VariableInstanceDataDetail.class)
                .withViewConfigurer(view -> view.setNewVariable(true))
                .newEntity()
                .withInitializer(variableInstanceData -> {
                    VariableValueInfo variableValueInfo = metadata.create(VariableValueInfo.class);
                    ObjectTypeInfo objectTypeInfo = metadata.create(ObjectTypeInfo.class);
                    variableValueInfo.setObject(objectTypeInfo);
                    variableInstanceData.setValueInfo(variableValueInfo);
                })
                .build()
                .open();
    }

    @Subscribe("variablesGrid.edit")
    public void onVariableGridEdit(final ActionPerformedEvent event) {
        dialogWindows.detail(variablesGrid)
                .withViewClass(VariableInstanceDataDetail.class)
                .withViewConfigurer(view -> view.setNewVariable(true))
                .editEntity(Objects.requireNonNull(variablesGrid.getSingleSelectedItem()))
                .build()
                .open();
    }
}