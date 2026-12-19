/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.caseinstance.column;

import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.flowset.control.view.util.ComponentHelper;
import io.jmix.flowui.fragment.FragmentDescriptor;
import io.jmix.flowui.fragmentrenderer.FragmentRenderer;
import io.jmix.flowui.fragmentrenderer.RendererItemContainer;
import io.jmix.flowui.view.ViewComponent;
import org.springframework.beans.factory.annotation.Autowired;

@FragmentDescriptor("case-instance-state-column-fragment.xml")
@RendererItemContainer("caseInstanceDc")
public class CaseInstanceStateColumnFragment extends FragmentRenderer<HorizontalLayout, CaseInstanceData> {

    @Autowired
    protected ComponentHelper componentHelper;

    @ViewComponent
    protected HorizontalLayout root;

    @Override
    public void setItem(CaseInstanceData item) {
        super.setItem(item);
        root.removeAll();
        if (item != null && item.getInstanceState() != null) {
            root.add(componentHelper.createCaseInstanceStateBadge(item.getInstanceState()));
        }
    }
}