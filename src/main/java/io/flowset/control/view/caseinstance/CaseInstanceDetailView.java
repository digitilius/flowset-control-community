/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.caseinstance;

import com.vaadin.flow.router.Route;
import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.ViewEngineConnectionFailedException;
import io.flowset.control.service.cmmn.CaseInstanceService;
import io.jmix.core.LoadContext;
import io.jmix.flowui.view.*;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Objects;

@Route(value = "bpm/case-instances/:id", layout = DefaultMainViewParent.class)
@ViewController(id = "bpm_CaseInstance.detail")
@ViewDescriptor("case-instance-detail-view.xml")
@EditedEntityContainer("caseInstanceDc")
@DialogMode(minWidth = "60em", width = "80%", minHeight="40em", height = "70%")
@PrimaryDetailView(CaseInstanceData.class)
public class CaseInstanceDetailView extends StandardDetailView<CaseInstanceData> {

    @Autowired
    protected CaseInstanceService caseInstanceService;

    @Install(to = "caseInstanceDl", target = Target.DATA_LOADER)
    protected CaseInstanceData caseInstanceDlLoadDelegate(final LoadContext<CaseInstanceData> loadContext) {
        String id = Objects.requireNonNull(loadContext.getId()).toString();
        try {
            return caseInstanceService.getById(id);
        } catch (EngineConnectionFailedException e) {
            throw new ViewEngineConnectionFailedException(e, this);
        }
    }
}