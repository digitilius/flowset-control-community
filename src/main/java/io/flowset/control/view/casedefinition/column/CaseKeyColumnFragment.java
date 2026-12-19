package io.flowset.control.view.casedefinition.column;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import io.flowset.control.entity.cmmn.CaseDefinitionData;
import io.flowset.control.view.entitydetaillink.EntityDetailLinkFragment;
import io.jmix.flowui.fragment.FragmentDescriptor;
import io.jmix.flowui.fragmentrenderer.RendererItemContainer;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewComponent;
import org.apache.commons.lang3.StringUtils;

@FragmentDescriptor("case-key-column-fragment.xml")
@RendererItemContainer("caseDefinitionDc")
public class CaseKeyColumnFragment extends EntityDetailLinkFragment<HorizontalLayout, CaseDefinitionData> {

    @ViewComponent
    protected JmixButton keyBtn;

    @Override
    public void setItem(CaseDefinitionData item) {
        super.setItem(item);
        String key = item.getKey();
        keyBtn.setVisible(StringUtils.isNotEmpty(key));
        keyBtn.setText(key);
    }

    @Subscribe(id = "keyBtn", subject = "clickListener")
    public void onKeyBtnClick(final ClickEvent<JmixButton> event) {
        openDetailView(CaseDefinitionData.class);
    }
}