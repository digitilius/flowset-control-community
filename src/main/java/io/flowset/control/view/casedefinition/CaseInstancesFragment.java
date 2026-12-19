/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.casedefinition;

import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.theme.lumo.LumoUtility;
import io.jmix.flowui.component.grid.DataGrid;
import io.flowset.control.entity.cmmn.CaseDefinitionData;
import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.flowset.control.entity.cmmn.CaseInstanceFilter;
import io.flowset.control.service.cmmn.CaseInstanceLoadContext;
import io.flowset.control.service.cmmn.CaseInstanceService;
import io.jmix.core.DataLoadContext;
import io.jmix.core.LoadContext;
import io.jmix.core.Metadata;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.fragment.Fragment;
import io.jmix.flowui.fragment.FragmentDescriptor;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.model.CollectionContainer;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.model.InstanceContainer;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.Target;
import io.jmix.flowui.view.View;
import io.jmix.flowui.view.ViewComponent;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static io.jmix.flowui.component.UiComponentUtils.getCurrentView;

@FragmentDescriptor("case-instances-fragment.xml")
public class CaseInstancesFragment extends Fragment<VerticalLayout> {

    @Autowired
    protected CaseInstanceService caseInstanceService;
    @Autowired
    protected Metadata metadata;
    @Autowired
    protected ViewNavigators viewNavigators;
    @ViewComponent
    protected InstanceContainer<CaseDefinitionData> caseDefinitionDc;
    @ViewComponent
    protected CollectionContainer<CaseInstanceData> caseInstancesDc;
    @ViewComponent
    protected CollectionLoader<CaseInstanceData> caseInstancesDl;
    @ViewComponent
    protected InstanceContainer<CaseInstanceFilter> caseInstanceFilterDc;
    @ViewComponent
    protected DataGrid<CaseInstanceData> caseInstancesGrid;

    @Subscribe(target = Target.HOST_CONTROLLER)
    public void onHostInit(final View.InitEvent event) {
        addClassNames(LumoUtility.Padding.NONE);
        CaseInstanceFilter filter = metadata.create(CaseInstanceFilter.class);
        caseInstanceFilterDc.setItem(filter);
    }

    @Subscribe(id = "caseDefinitionDc", target = Target.DATA_CONTAINER)
    public void onCaseDefinitionDcItemChange(final InstanceContainer.ItemChangeEvent<CaseDefinitionData> event) {
        if (event.getItem() != null) {
            caseInstancesDl.load();
        }
    }

    @Install(to = "caseInstancesDl", target = Target.DATA_LOADER)
    protected List<CaseInstanceData> caseInstancesLoadDelegate(LoadContext<CaseInstanceData> loadContext) {
        CaseDefinitionData definition = caseDefinitionDc.getItem();
        if (definition == null) {
            return List.of();
        }
        CaseInstanceFilter filter = caseInstanceFilterDc.getItem();
        filter.setCaseDefinitionId(definition.getCaseDefinitionId());
        CaseInstanceLoadContext context = new CaseInstanceLoadContext().setFilter(filter);
        LoadContext.Query query = loadContext.getQuery();
        if (query != null) {
            context.setFirstResult(query.getFirstResult())
                    .setMaxResults(query.getMaxResults())
                    .setSort(query.getSort());
        }
        return caseInstanceService.findAll(context);
    }

    @Install(to = "caseInstancesPagination", subject = "totalCountDelegate")
    protected Integer caseInstancesPaginationTotalCountDelegate(final DataLoadContext dataLoadContext) {
        CaseDefinitionData definition = caseDefinitionDc.getItem();
        if (definition == null) {
            return 0;
        }
        CaseInstanceFilter filter = metadata.create(CaseInstanceFilter.class);
        filter.setCaseDefinitionId(definition.getCaseDefinitionId());
        return (int) caseInstanceService.getCount(filter);
    }

    @Subscribe("caseInstancesGrid.edit")
    public void onCaseInstancesGridEdit(ActionPerformedEvent event) {
        CaseInstanceData selectedItem = caseInstancesGrid.getSingleSelectedItem();
        if (selectedItem == null) {
            return;
        }
        viewNavigators.detailView(getCurrentView(), CaseInstanceData.class)
                .withRouteParameters(new com.vaadin.flow.router.RouteParameters("id", selectedItem.getCaseInstanceId()))
                .withBackwardNavigation(true)
                .navigate();
    }

}