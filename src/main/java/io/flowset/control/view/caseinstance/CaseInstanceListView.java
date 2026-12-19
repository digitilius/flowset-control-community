/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.caseinstance;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.theme.lumo.LumoUtility;
import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.flowset.control.entity.cmmn.CaseInstanceFilter;
import io.flowset.control.facet.urlqueryparameters.CaseInstanceListQueryParamBinder;
import io.flowset.control.service.cmmn.CaseInstanceLoadContext;
import io.flowset.control.service.cmmn.CaseInstanceService;
import io.flowset.control.view.AbstractListViewWithDelayedLoad;
import io.jmix.core.DataLoadContext;
import io.jmix.core.LoadContext;
import io.jmix.core.Metadata;
import io.jmix.flowui.component.formlayout.JmixFormLayout;
import io.jmix.flowui.component.pagination.SimplePagination;
import io.jmix.flowui.facet.UrlQueryParametersFacet;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.model.InstanceContainer;
import io.jmix.flowui.view.*;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

@Route(value = "bpm/case-instances", layout = DefaultMainViewParent.class)
@ViewController(id = "bpm_CaseInstance.list")
@ViewDescriptor("case-instance-list-view.xml")
@LookupComponent("caseInstancesGrid")
public class CaseInstanceListView extends AbstractListViewWithDelayedLoad<CaseInstanceData> {

    @ViewComponent
    protected UrlQueryParametersFacet urlQueryParameters;
    @Autowired
    protected Metadata metadata;
    @Autowired
    protected CaseInstanceService caseInstanceService;
    @ViewComponent
    protected InstanceContainer<CaseInstanceFilter> caseInstanceFilterDc;
    @ViewComponent
    protected JmixFormLayout filterFormLayout;
    @ViewComponent
    protected HorizontalLayout filterPanel;
    @ViewComponent
    protected CollectionLoader<CaseInstanceData> caseInstancesDl;
    @ViewComponent
    protected SimplePagination caseInstancesPagination;

    protected CaseInstanceListQueryParamBinder urlQueryParamBinder;

    @Subscribe
    public void onInit(final InitEvent event) {
        addClassNames(LumoUtility.Padding.Top.SMALL);
        initFilterFormStyles();
        initFilter();
        registerQueryParamBinders();
    }

    @Subscribe(id = "clearBtn", subject = "clickListener")
    public void onClearBtnClick(final ClickEvent<JmixButton> event) {
        CaseInstanceFilter filter = caseInstanceFilterDc.getItem();
        filter.setCaseInstanceId(null);
        filter.setCaseDefinitionKey(null);
        filter.setBusinessKey(null);
        filter.setActiveOnly(true);
        urlQueryParamBinder.resetParameters();
    }

    protected void initFilter() {
        CaseInstanceFilter filter = metadata.create(CaseInstanceFilter.class);
        filter.setActiveOnly(true);
        caseInstanceFilterDc.setItem(filter);
    }

    protected void initFilterFormStyles() {
        filterFormLayout.getOwnComponents().forEach(c -> c.addClassName(LumoUtility.Padding.Top.XSMALL));
        filterPanel.addClassNames(LumoUtility.Padding.Top.XSMALL, LumoUtility.Padding.Left.MEDIUM,
                LumoUtility.Padding.Bottom.XSMALL, LumoUtility.Padding.Right.MEDIUM,
                LumoUtility.Border.ALL, LumoUtility.BorderRadius.LARGE, LumoUtility.BorderColor.CONTRAST_20);
    }

    @Install(to = "caseInstancesPagination", subject = "totalCountDelegate")
    protected Integer caseInstancesPaginationTotalCountDelegate(final DataLoadContext dataLoadContext) {
        return (int) caseInstanceService.getCount(caseInstanceFilterDc.getItemOrNull());
    }

    @Install(to = "caseInstancesDl", target = Target.DATA_LOADER)
    protected List<CaseInstanceData> caseInstancesDlLoadDelegate(LoadContext<CaseInstanceData> loadContext) {
        LoadContext.Query query = loadContext.getQuery();
        CaseInstanceFilter filter = caseInstanceFilterDc.getItemOrNull();
        CaseInstanceLoadContext context = new CaseInstanceLoadContext().setFilter(filter);
        if (query != null) {
            context.setFirstResult(query.getFirstResult())
                    .setMaxResults(query.getMaxResults())
                    .setSort(query.getSort());
        }
        return loadItemsWithStateHandling(() -> caseInstanceService.findAll(context));
    }

    @Override
    protected void loadData() {
        caseInstancesDl.load();
    }

    @Subscribe("caseInstancesGrid.refresh")
    public void onCaseInstancesGridRefresh(final ActionPerformedEvent event) {
        startLoadData();
    }

    @Subscribe("applyFilter")
    public void onApplyFilter(final ActionPerformedEvent event) {
        startLoadData();
    }

    protected void registerQueryParamBinders() {
        urlQueryParamBinder = new CaseInstanceListQueryParamBinder(
                caseInstanceFilterDc, this::startLoadData, filterFormLayout);
        urlQueryParameters.registerBinder(urlQueryParamBinder);
        registerPaginationParameterBinder(caseInstancesPagination);
    }
}