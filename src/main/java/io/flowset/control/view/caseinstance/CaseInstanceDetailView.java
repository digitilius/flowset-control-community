/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.caseinstance;

import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.FlexLayout;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.tabs.Tab;
import com.vaadin.flow.data.renderer.Renderer;
import com.vaadin.flow.data.renderer.TextRenderer;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.theme.lumo.LumoUtility;
import io.flowset.control.entity.cmmn.*;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.ViewEngineConnectionFailedException;
import io.flowset.control.service.cmmn.CaseInstanceService;
import io.flowset.control.view.event.TitleUpdateEvent;
import io.flowset.control.view.util.ComponentHelper;
import io.jmix.core.LoadContext;
import io.jmix.core.security.CurrentAuthentication;
import io.jmix.flowui.DialogWindows;
import io.jmix.flowui.UiComponents;
import io.jmix.flowui.UiEventPublisher;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.component.tabsheet.JmixTabSheet;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.model.CollectionContainer;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.model.InstanceContainer;
import io.jmix.flowui.model.InstanceLoader;
import io.jmix.flowui.view.*;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Base64;
import java.util.List;
import java.util.Objects;

@Route(value = "bpm/case-instances/:id", layout = DefaultMainViewParent.class)
@ViewController(id = "bpm_CaseInstance.detail")
@ViewDescriptor("case-instance-detail-view.xml")
@EditedEntityContainer("caseInstanceDc")
@DialogMode(minWidth = "80em", width = "90%", minHeight = "50em", height = "80%")
@PrimaryDetailView(CaseInstanceData.class)
public class CaseInstanceDetailView extends StandardDetailView<CaseInstanceData> {

    @Autowired
    protected CaseInstanceService caseInstanceService;
    @Autowired
    protected UiComponents uiComponents;
    @Autowired
    protected UiEventPublisher uiEventPublisher;
    @Autowired
    protected ComponentHelper componentHelper;
    @Autowired
    protected DialogWindows dialogWindows;
    @Autowired
    protected CurrentAuthentication currentAuthentication;
    @ViewComponent
    protected MessageBundle messageBundle;

    @ViewComponent
    protected InstanceContainer<CaseInstanceData> caseInstanceDc;
    @ViewComponent
    protected InstanceLoader<CaseInstanceData> caseInstanceDl;
    @ViewComponent
    protected CollectionLoader<PlanItemInstanceData> planItemsDl;
    @ViewComponent
    protected CollectionLoader<CaseMilestoneData> milestonesDl;
    @ViewComponent
    protected CollectionLoader<VariableInstanceData> variablesDl;
    @ViewComponent
    protected CollectionLoader<CmmnHumanTaskData> humanTasksDl;
    @ViewComponent
    protected CollectionContainer<PlanItemInstanceData> planItemsDc;
    @ViewComponent
    protected CollectionContainer<CmmnHumanTaskData> humanTasksDc;
    @ViewComponent
    protected HorizontalLayout stageStripBox;
    @ViewComponent
    protected VerticalLayout diagramBox;
    @ViewComponent
    protected JmixTabSheet tabSheet;
    @ViewComponent
    protected JmixButton terminateBtn;
    @ViewComponent
    protected DataGrid<CmmnHumanTaskData> humanTasksGrid;
    @ViewComponent("tabSheet.humanTasksTab")
    protected Tab humanTasksTab;
    @ViewComponent("humanTasksGrid.claim")
    protected io.jmix.flowui.kit.action.Action claimHumanTaskAction;
    @ViewComponent("humanTasksGrid.unclaim")
    protected io.jmix.flowui.kit.action.Action unclaimHumanTaskAction;
    @ViewComponent("humanTasksGrid.complete")
    protected io.jmix.flowui.kit.action.Action completeHumanTaskAction;

    protected Image diagramImage;
    protected Span diagramUnavailableLabel;
    protected String title = "";

    @Subscribe
    public void onInit(final InitEvent event) {
        initDiagramArea();
        initTabIcons();
    }

    @Subscribe
    public void onReady(final ReadyEvent event) {
        sendUpdateViewTitleEvent();
    }

    @Override
    public String getPageTitle() {
        return title;
    }

    @Install(to = "caseInstanceDl", target = Target.DATA_LOADER)
    protected CaseInstanceData caseInstanceDlLoadDelegate(final LoadContext<CaseInstanceData> loadContext) {
        String id = Objects.requireNonNull(loadContext.getId()).toString();
        try {
            return caseInstanceService.getById(id);
        } catch (EngineConnectionFailedException e) {
            throw new ViewEngineConnectionFailedException(e, this);
        }
    }

    @Subscribe(id = "caseInstanceDc", target = Target.DATA_CONTAINER)
    protected void onCaseInstanceDcItemChange(InstanceContainer.ItemChangeEvent<CaseInstanceData> event) {
        CaseInstanceData instance = event.getItem();
        if (instance == null) {
            return;
        }
        refreshDiagram(instance);
        refreshStageStrip(instance.getCaseInstanceId());
        loadTabData();
        updateActionsVisibility(instance);
        sendUpdateViewTitleEvent();
    }

    protected void loadTabData() {
        String caseInstanceId = getEditedEntity().getCaseInstanceId();
        planItemsDl.load();
        milestonesDl.load();
        variablesDl.load();
        humanTasksDl.load();
        humanTasksTab.setLabel(messageBundle.formatMessage("humanTasksTab.label", humanTasksDc.getItems().size()));
    }

    protected void updateActionsVisibility(CaseInstanceData instance) {
        boolean active = instance.getInstanceState() == CaseInstanceState.ACTIVE
                || Boolean.TRUE.equals(instance.getActive());
        terminateBtn.setVisible(active);
        claimHumanTaskAction.setVisible(active);
        unclaimHumanTaskAction.setVisible(active);
        completeHumanTaskAction.setVisible(active);
    }

    @Install(to = "planItemsDl", target = Target.DATA_LOADER)
    protected List<PlanItemInstanceData> planItemsDlLoadDelegate(LoadContext<PlanItemInstanceData> loadContext) {
        CaseInstanceData instance = caseInstanceDc.getItemOrNull();
        if (instance == null) {
            return List.of();
        }
        return caseInstanceService.findPlanItemInstances(instance.getCaseInstanceId());
    }

    @Install(to = "milestonesDl", target = Target.DATA_LOADER)
    protected List<CaseMilestoneData> milestonesDlLoadDelegate(LoadContext<CaseMilestoneData> loadContext) {
        CaseInstanceData instance = caseInstanceDc.getItemOrNull();
        if (instance == null) {
            return List.of();
        }
        return caseInstanceService.findMilestones(instance.getCaseInstanceId());
    }

    @Install(to = "variablesDl", target = Target.DATA_LOADER)
    protected List<VariableInstanceData> variablesDlLoadDelegate(LoadContext<VariableInstanceData> loadContext) {
        CaseInstanceData instance = caseInstanceDc.getItemOrNull();
        if (instance == null) {
            return List.of();
        }
        return caseInstanceService.findVariables(instance.getCaseInstanceId());
    }

    @Install(to = "humanTasksDl", target = Target.DATA_LOADER)
    protected List<CmmnHumanTaskData> humanTasksDlLoadDelegate(LoadContext<CmmnHumanTaskData> loadContext) {
        CaseInstanceData instance = caseInstanceDc.getItemOrNull();
        if (instance == null) {
            return List.of();
        }
        return caseInstanceService.findHumanTasks(instance.getCaseInstanceId());
    }

    protected void refreshStageStrip(String caseInstanceId) {
        stageStripBox.removeAll();
        List<CaseStageData> stages = caseInstanceService.getStageOverview(caseInstanceId);
        for (CaseStageData stage : stages) {
            stageStripBox.add(createStageChip(stage));
        }
        if (stages.isEmpty()) {
            Span empty = uiComponents.create(Span.class);
            empty.setText(messageBundle.getMessage("stageOverview.empty"));
            empty.addClassNames(LumoUtility.TextColor.SECONDARY);
            stageStripBox.add(empty);
        }
    }

    protected Span createStageChip(CaseStageData stage) {
        Span chip = uiComponents.create(Span.class);
        chip.getElement().getThemeList().add("badge pill");
        if (Boolean.TRUE.equals(stage.getCurrent())) {
            chip.getElement().getThemeList().add("primary");
        } else if (Boolean.TRUE.equals(stage.getEnded())) {
            chip.getElement().getThemeList().add("contrast");
        } else {
            chip.getElement().getThemeList().add("contrast");
        }
        chip.setText(stage.getName() != null ? stage.getName() : stage.getId());
        chip.addClassNames(LumoUtility.Padding.Horizontal.SMALL);
        return chip;
    }

    protected void initDiagramArea() {
        diagramImage = new Image();
        diagramImage.setMaxWidth("100%");
        diagramImage.setVisible(false);
        diagramUnavailableLabel = new Span();
        diagramUnavailableLabel.addClassNames(LumoUtility.TextColor.SECONDARY, LumoUtility.Padding.MEDIUM);
        diagramUnavailableLabel.setText(messageBundle.getMessage("diagramUnavailable"));
        diagramUnavailableLabel.setVisible(false);
        diagramBox.removeAll();
        diagramBox.add(diagramImage, diagramUnavailableLabel);
        diagramBox.addClassNames(LumoUtility.AlignItems.CENTER, LumoUtility.JustifyContent.CENTER);
    }

    protected void refreshDiagram(CaseInstanceData instance) {
        byte[] image = caseInstanceService.getDiagramImage(instance.getCaseInstanceId());
        if (image != null && image.length > 0) {
            diagramImage.setSrc("data:image/png;base64," + Base64.getEncoder().encodeToString(image));
            diagramImage.setVisible(true);
            diagramUnavailableLabel.setVisible(false);
        } else {
            diagramImage.setVisible(false);
            diagramUnavailableLabel.setVisible(true);
        }
    }

    protected void initTabIcons() {
        tabSheet.getTabAt(0).addComponentAsFirst(VaadinIcon.LIST.create());
        tabSheet.getTabAt(1).addComponentAsFirst(VaadinIcon.FLAG.create());
        tabSheet.getTabAt(2).addComponentAsFirst(VaadinIcon.COG.create());
        tabSheet.getTabAt(3).addComponentAsFirst(VaadinIcon.USER_CARD.create());
    }

    protected void sendUpdateViewTitleEvent() {
        CaseInstanceData instance = getEditedEntity();
        if (instance == null) {
            return;
        }
        this.title = messageBundle.formatMessage("caseInstanceDetailView.title",
                StringUtils.defaultIfEmpty(instance.getBusinessKey(), instance.getCaseInstanceId()));

        FlexLayout flexLayout = uiComponents.create(FlexLayout.class);
        flexLayout.addClassNames(LumoUtility.Margin.Left.XSMALL, LumoUtility.Gap.SMALL, LumoUtility.AlignItems.CENTER);
        flexLayout.add(componentHelper.createCaseInstanceStateBadge(instance.getInstanceState()));
        uiEventPublisher.publishEventForCurrentUI(new TitleUpdateEvent(this, title, flexLayout));
    }

    @Subscribe("terminateBtn")
    public void onTerminateBtnClick(final com.vaadin.flow.component.ClickEvent<JmixButton> event) {
        dialogWindows.view(this, CaseInstanceTerminateView.class)
                .withViewConfigurer(view -> view.setCaseInstance(getEditedEntity()))
                .withAfterCloseListener(closeEvent -> {
                    if (closeEvent.closedWith(StandardOutcome.SAVE)) {
                        caseInstanceDl.load();
                    }
                })
                .open();
    }

    @Subscribe("humanTasksGrid.claim")
    public void onHumanTasksGridClaim(final ActionPerformedEvent event) {
        CmmnHumanTaskData task = humanTasksGrid.getSingleSelectedItem();
        if (task == null) {
            return;
        }
        String assignee = currentAuthentication.getUser().getUsername();
        caseInstanceService.claimHumanTask(task.getId(), assignee);
        reloadHumanTasks();
    }

    @Subscribe("humanTasksGrid.unclaim")
    public void onHumanTasksGridUnclaim(final ActionPerformedEvent event) {
        CmmnHumanTaskData task = humanTasksGrid.getSingleSelectedItem();
        if (task == null) {
            return;
        }
        caseInstanceService.unclaimHumanTask(task.getId());
        reloadHumanTasks();
    }

    @Subscribe("humanTasksGrid.complete")
    public void onHumanTasksGridComplete(final ActionPerformedEvent event) {
        CmmnHumanTaskData task = humanTasksGrid.getSingleSelectedItem();
        if (task == null) {
            return;
        }
        dialogWindows.view(this, CmmnTaskCompleteView.class)
                .withViewConfigurer(view -> view.setHumanTask(task))
                .withAfterCloseListener(closeEvent -> reloadHumanTasks())
                .open();
    }

    protected void reloadHumanTasks() {
        String selectedTaskId = humanTasksGrid.getSingleSelectedItem() != null
                ? humanTasksGrid.getSingleSelectedItem().getId()
                : null;
        humanTasksDl.load();
        humanTasksGrid.getDataProvider().refreshAll();
        humanTasksTab.setLabel(messageBundle.formatMessage("humanTasksTab.label", humanTasksDc.getItems().size()));
        if (selectedTaskId != null) {
            humanTasksDc.getItems().stream()
                    .filter(task -> selectedTaskId.equals(task.getId()))
                    .findFirst()
                    .ifPresent(task -> {
                        humanTasksGrid.deselectAll();
                        humanTasksGrid.select(task);
                    });
        }
        refreshStageStrip(getEditedEntity().getCaseInstanceId());
        planItemsDl.load();
    }

    @Supply(to = "variablesGrid.value", subject = "renderer")
    protected Renderer<VariableInstanceData> variableValueRenderer() {
        return new TextRenderer<>(e -> e.getValue() != null ? e.getValue().toString() : null);
    }
}