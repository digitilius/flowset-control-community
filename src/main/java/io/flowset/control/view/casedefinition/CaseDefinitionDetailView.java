/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.casedefinition;

import com.vaadin.flow.component.AbstractField;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.FlexLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.tabs.Tab;
import com.vaadin.flow.data.provider.Query;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.theme.lumo.LumoUtility;
import io.flowset.control.entity.cmmn.CaseDefinitionData;
import io.flowset.control.entity.cmmn.CaseDefinitionFilter;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.ViewEngineConnectionFailedException;
import io.flowset.control.service.cmmn.CaseDefinitionLoadContext;
import io.flowset.control.service.cmmn.CaseDefinitionService;
import io.flowset.control.view.casedefinition.detail.GeneralPanelFragment;
import io.flowset.control.view.event.TitleUpdateEvent;
import io.jmix.core.DataManager;
import io.jmix.core.LoadContext;
import io.jmix.core.Sort;
import io.jmix.flowui.UiComponents;
import io.jmix.flowui.UiEventPublisher;
import io.jmix.flowui.component.codeeditor.CodeEditor;
import io.jmix.flowui.component.combobox.JmixComboBox;
import io.jmix.flowui.component.tabsheet.JmixTabSheet;
import io.jmix.flowui.model.InstanceContainer;
import io.jmix.flowui.model.InstanceLoader;
import io.jmix.flowui.view.*;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Base64;
import java.util.Objects;
import java.util.stream.Stream;

@Route(value = "bpm/case-definitions/:id", layout = DefaultMainViewParent.class)
@ViewController(id = "bpm_CaseDefinition.detail")
@ViewDescriptor("case-definition-detail-view.xml")
@EditedEntityContainer("caseDefinitionDc")
@DialogMode(minWidth = "80em", width = "90%", minHeight = "50em", height = "80%")
@PrimaryDetailView(CaseDefinitionData.class)
public class CaseDefinitionDetailView extends StandardDetailView<CaseDefinitionData> {

    @Autowired
    protected CaseDefinitionService caseDefinitionService;
    @Autowired
    protected UiComponents uiComponents;
    @Autowired
    protected UiEventPublisher uiEventPublisher;
    @ViewComponent
    protected MessageBundle messageBundle;
    @Autowired
    protected DataManager dataManager;

    @ViewComponent
    protected InstanceContainer<CaseDefinitionData> caseDefinitionDc;
    @ViewComponent
    protected JmixComboBox<CaseDefinitionData> versionComboBox;
    @ViewComponent
    protected CodeEditor cmmnXmlEditor;
    @ViewComponent
    protected JmixTabSheet tabSheet;
    @ViewComponent
    protected InstanceLoader<CaseDefinitionData> caseDefinitionDl;
    @ViewComponent
    protected GeneralPanelFragment generalPanel;
    @ViewComponent("tabSheet.caseInstancesTab")
    protected Tab caseInstancesTab;
    @ViewComponent
    protected VerticalLayout diagramBox;

    protected Image diagramImage;
    protected Span diagramUnavailableLabel;
    protected String title = "";

    @Subscribe
    public void onInit(final InitEvent event) {
        initTabIcons();
        initDiagramArea();
    }

    @Subscribe
    public void onReady(final ReadyEvent event) {
        sendUpdateViewTitleEvent();
    }

    @Override
    public String getPageTitle() {
        return title;
    }

    @Subscribe
    protected void onBeforeShow(BeforeShowEvent event) {
        caseDefinitionDl.load();
        initVersionLookup(getEditedEntity());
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

    protected void initTabIcons() {
        tabSheet.getTabAt(0).addComponentAsFirst(VaadinIcon.USERS.create());
        tabSheet.getTabAt(1).addComponentAsFirst(VaadinIcon.FILE_CODE.create());
    }

    @Install(to = "caseDefinitionDl", target = Target.DATA_LOADER)
    protected CaseDefinitionData caseDefinitionDlDelegate(final LoadContext<CaseDefinitionData> loadContext) {
        CaseDefinitionData item = caseDefinitionDc.getItemOrNull();
        String id = item == null ? Objects.requireNonNull(loadContext.getId()).toString() : item.getId();
        try {
            return caseDefinitionService.getById(id);
        } catch (EngineConnectionFailedException e) {
            throw new ViewEngineConnectionFailedException(e, this);
        }
    }

    @Subscribe("versionComboBox")
    protected void onVersionLookupValueChange(
            AbstractField.ComponentValueChangeEvent<ComboBox<CaseDefinitionData>, CaseDefinitionData> event) {
        if (event.isFromClient()) {
            caseDefinitionDc.setItem(event.getValue());
            sendUpdateViewTitleEvent();
        }
    }

    @Subscribe(id = "caseDefinitionDc", target = Target.DATA_CONTAINER)
    protected void onCaseDefinitionDcItemChange(InstanceContainer.ItemChangeEvent<CaseDefinitionData> event) {
        CaseDefinitionData definition = event.getItem();
        if (definition == null) {
            return;
        }

        String cmmnXml = caseDefinitionService.getCmmnXml(definition.getCaseDefinitionId());
        cmmnXmlEditor.setValue(cmmnXml != null ? cmmnXml : "");
        refreshDiagram(definition);
        generalPanel.refresh();
        updateCaseInstancesTabCount(definition);

        sendUpdateViewTitleEvent();
    }

    protected void refreshDiagram(CaseDefinitionData definition) {
        byte[] image = caseDefinitionService.getDiagramImage(definition.getCaseDefinitionId());
        if (image != null && image.length > 0) {
            diagramImage.setSrc("data:image/png;base64," + Base64.getEncoder().encodeToString(image));
            diagramImage.setVisible(true);
            diagramUnavailableLabel.setVisible(false);
        } else {
            diagramImage.setVisible(false);
            diagramUnavailableLabel.setVisible(true);
        }
    }

    @Install(to = "versionComboBox", subject = "itemsFetchCallback")
    protected Stream<CaseDefinitionData> versionComboBoxItemsFetchCallback(final Query<Object, String> query) {
        int limit = query.getLimit();
        int offset = query.getOffset();

        CaseDefinitionFilter filter = dataManager.create(CaseDefinitionFilter.class);
        filter.setKey(getEditedEntity().getKey());
        filter.setLatestVersionOnly(false);

        query.getFilter().ifPresent(s -> {
            if (StringUtils.isNotBlank(s) && NumberUtils.isParsable(s)) {
                filter.setVersion(Integer.parseInt(s));
            }
        });

        CaseDefinitionLoadContext loadContext = new CaseDefinitionLoadContext()
                .setFilter(filter)
                .setSort(Sort.by(Sort.Direction.DESC, "version"))
                .setFirstResult(offset)
                .setMaxResults(limit);

        return caseDefinitionService.findAll(loadContext).stream();
    }

    @Install(to = "versionComboBox", subject = "itemLabelGenerator")
    protected String versionComboBoxItemLabelGenerator(final CaseDefinitionData item) {
        return item.getVersion() != null ? String.valueOf(item.getVersion()) : null;
    }

    protected void updateCaseInstancesTabCount(CaseDefinitionData definition) {
        long count = caseDefinitionService.getCaseInstanceCount(definition.getCaseDefinitionId());
        caseInstancesTab.setLabel(messageBundle.formatMessage("caseInstancesTab.label", count));
        caseInstancesTab.addComponentAsFirst(VaadinIcon.USERS.create());
    }

    protected void sendUpdateViewTitleEvent() {
        this.title = messageBundle.formatMessage("caseDefinition.title.name", getEditedEntity().getKey());

        FlexLayout flexLayout = uiComponents.create(FlexLayout.class);
        flexLayout.addClassNames(LumoUtility.Margin.Left.XSMALL, LumoUtility.Gap.SMALL, LumoUtility.AlignItems.CENTER);

        Span version = uiComponents.create(Span.class);
        version.addClassNames(LumoUtility.TextColor.SECONDARY, LumoUtility.FontWeight.BOLD);
        version.setText(messageBundle.formatMessage("caseDefinition.title.version",
                getEditedEntity().getVersion().toString()));
        flexLayout.add(version);

        uiEventPublisher.publishEventForCurrentUI(new TitleUpdateEvent(this, title, flexLayout));
    }

    protected void initVersionLookup(CaseDefinitionData definition) {
        versionComboBox.setValue(definition);
    }
}