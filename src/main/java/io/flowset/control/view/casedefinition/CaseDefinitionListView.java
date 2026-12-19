package io.flowset.control.view.casedefinition;

import com.google.common.base.Strings;
import com.vaadin.flow.component.AbstractField;
import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.theme.lumo.LumoUtility;
import io.flowset.control.entity.cmmn.CaseDefinitionData;
import io.flowset.control.entity.cmmn.CaseDefinitionFilter;
import io.flowset.control.facet.urlqueryparameters.CaseDefinitionListQueryParamBinder;
import io.flowset.control.service.cmmn.CaseDefinitionLoadContext;
import io.flowset.control.service.cmmn.CaseDefinitionService;
import io.flowset.control.view.AbstractListViewWithDelayedLoad;
import io.jmix.core.DataLoadContext;
import io.jmix.core.LoadContext;
import io.jmix.core.Metadata;
import io.jmix.flowui.component.SupportsTypedValue;
import io.jmix.flowui.component.checkbox.JmixCheckbox;
import io.jmix.flowui.component.formlayout.JmixFormLayout;
import io.jmix.flowui.component.pagination.SimplePagination;
import io.jmix.flowui.component.textfield.TypedTextField;
import io.jmix.flowui.facet.UrlQueryParametersFacet;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.model.InstanceContainer;
import io.jmix.flowui.view.DefaultMainViewParent;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.Target;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

@Route(value = "bpm/case-definitions", layout = DefaultMainViewParent.class)
@ViewController(id = "bpm_CaseDefinition.list")
@ViewDescriptor("case-definition-list-view.xml")
public class CaseDefinitionListView extends AbstractListViewWithDelayedLoad<CaseDefinitionData> {

    @ViewComponent
    protected UrlQueryParametersFacet urlQueryParameters;
    @Autowired
    protected Metadata metadata;
    @Autowired
    protected CaseDefinitionService caseDefinitionService;
    @ViewComponent
    protected InstanceContainer<CaseDefinitionFilter> caseDefinitionFilterDc;
    @ViewComponent
    protected JmixFormLayout filterFormLayout;
    @ViewComponent
    protected HorizontalLayout filterPanel;
    @ViewComponent
    protected CollectionLoader<CaseDefinitionData> caseDefinitionsDl;
    @ViewComponent
    protected TypedTextField<String> nameField;
    @ViewComponent
    protected JmixCheckbox lastVersionOnlyCb;
    @ViewComponent
    protected SimplePagination caseDefinitionPagination;

    protected CaseDefinitionListQueryParamBinder urlQueryParamBinder;

    @Subscribe
    public void onInit(final InitEvent event) {
        addClassNames(LumoUtility.Padding.Top.SMALL);
        initFilterFormStyles();
        initFilter();
        registerQueryParamBinders();
    }

    @Subscribe(id = "clearBtn", subject = "clickListener")
    public void onClearBtnClick(final ClickEvent<JmixButton> event) {
        CaseDefinitionFilter filter = caseDefinitionFilterDc.getItem();
        filter.setKeyLike(null);
        filter.setNameLike(null);
        filter.setLatestVersionOnly(true);
        urlQueryParamBinder.resetParameters();
    }

    @Subscribe("nameField")
    public void onNameFieldComponentValueChange(
            final AbstractField.ComponentValueChangeEvent<TypedTextField<String>, String> event) {
        boolean nameEmpty = Strings.isNullOrEmpty(nameField.getValue());
        if (!nameEmpty) {
            lastVersionOnlyCb.setValue(false);
        }
        lastVersionOnlyCb.setReadOnly(!nameEmpty);
        if (event.isFromClient()) {
            startLoadData();
        }
    }

    @Subscribe("keyField")
    public void onKeyFieldTypedValueChange(
            final SupportsTypedValue.TypedValueChangeEvent<TypedTextField<String>, String> event) {
        if (event.isFromClient()) {
            startLoadData();
        }
    }

    @Subscribe("lastVersionOnlyCb")
    public void onLastVersionOnlyCbComponentValueChange(
            final AbstractField.ComponentValueChangeEvent<JmixCheckbox, Boolean> event) {
        if (event.isFromClient()) {
            startLoadData();
        }
    }

    protected void initFilter() {
        CaseDefinitionFilter filter = metadata.create(CaseDefinitionFilter.class);
        filter.setLatestVersionOnly(true);
        caseDefinitionFilterDc.setItem(filter);
    }

    protected void initFilterFormStyles() {
        filterFormLayout.getOwnComponents().forEach(c -> c.addClassName(LumoUtility.Padding.Top.XSMALL));
        filterPanel.addClassNames(LumoUtility.Padding.Top.XSMALL, LumoUtility.Padding.Left.MEDIUM,
                LumoUtility.Padding.Bottom.XSMALL, LumoUtility.Padding.Right.MEDIUM,
                LumoUtility.Border.ALL, LumoUtility.BorderRadius.LARGE, LumoUtility.BorderColor.CONTRAST_20);
    }

    @Install(to = "caseDefinitionPagination", subject = "totalCountDelegate")
    protected Integer caseDefinitionPaginationTotalCountDelegate(final DataLoadContext dataLoadContext) {
        return (int) caseDefinitionService.getCount(caseDefinitionFilterDc.getItemOrNull());
    }

    @Install(to = "caseDefinitionsDl", target = Target.DATA_LOADER)
    protected List<CaseDefinitionData> caseDefinitionsDlLoadDelegate(
            LoadContext<CaseDefinitionData> loadContext) {
        LoadContext.Query query = loadContext.getQuery();
        CaseDefinitionFilter filter = caseDefinitionFilterDc.getItemOrNull();
        CaseDefinitionLoadContext context = new CaseDefinitionLoadContext().setFilter(filter);
        if (query != null) {
            context.setFirstResult(query.getFirstResult())
                    .setMaxResults(query.getMaxResults())
                    .setSort(query.getSort());
        }
        return loadItemsWithStateHandling(() -> caseDefinitionService.findAll(context));
    }

    @Override
    protected void loadData() {
        caseDefinitionsDl.load();
    }

    @Subscribe("caseDefinitionsGrid.refresh")
    public void onCaseDefinitionsGridRefresh(final ActionPerformedEvent event) {
        startLoadData();
    }

    protected void registerQueryParamBinders() {
        urlQueryParamBinder = new CaseDefinitionListQueryParamBinder(
                caseDefinitionFilterDc, this::startLoadData, filterFormLayout);
        urlQueryParameters.registerBinder(urlQueryParamBinder);
        registerPaginationParameterBinder(caseDefinitionPagination);
    }
}