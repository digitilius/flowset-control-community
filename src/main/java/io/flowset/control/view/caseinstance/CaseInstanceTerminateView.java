/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.caseinstance;

import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.flowset.control.service.cmmn.CaseInstanceService;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.view.*;
import org.springframework.beans.factory.annotation.Autowired;

@ViewController("bpm_CaseInstanceTerminateView")
@ViewDescriptor("case-instance-terminate-view.xml")
@DialogMode(width = "32em")
public class CaseInstanceTerminateView extends StandardView {

    @Autowired
    protected CaseInstanceService caseInstanceService;
    @Autowired
    protected Notifications notifications;
    @ViewComponent
    protected MessageBundle messageBundle;

    protected CaseInstanceData caseInstance;

    public void setCaseInstance(CaseInstanceData caseInstance) {
        this.caseInstance = caseInstance;
    }

    @Subscribe("terminateAction")
    public void onTerminateAction(final ActionPerformedEvent event) {
        caseInstanceService.terminate(caseInstance.getCaseInstanceId());
        notifications.create(messageBundle.getMessage("caseInstanceTerminated"))
                .withType(Notifications.Type.SUCCESS)
                .show();
        close(StandardOutcome.SAVE);
    }

    @Subscribe("cancelAction")
    public void onCancelAction(final ActionPerformedEvent event) {
        close(StandardOutcome.DISCARD);
    }
}