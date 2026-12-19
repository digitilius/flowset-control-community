package io.flowset.control.view.caseinstance.column;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.flowset.control.view.entitydetaillink.EntityDetailLinkFragment;
import io.jmix.flowui.fragment.FragmentDescriptor;
import io.jmix.flowui.fragmentrenderer.RendererItemContainer;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewComponent;
import org.apache.commons.lang3.StringUtils;

@FragmentDescriptor("case-instance-id-column-fragment.xml")
@RendererItemContainer("caseInstanceDc")
public class CaseInstanceIdColumnFragment extends EntityDetailLinkFragment<HorizontalLayout, CaseInstanceData> {

    @ViewComponent
    protected JmixButton idBtn;

    @Override
    public void setItem(CaseInstanceData item) {
        super.setItem(item);
        String id = item.getCaseInstanceId();
        idBtn.setVisible(StringUtils.isNotEmpty(id));
        idBtn.setText(id);
    }

    @Subscribe(id = "idBtn", subject = "clickListener")
    public void onIdBtnClick(final ClickEvent<JmixButton> event) {
        openDetailView(CaseInstanceData.class);
    }
}