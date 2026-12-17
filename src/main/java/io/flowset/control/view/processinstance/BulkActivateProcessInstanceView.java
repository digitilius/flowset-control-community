package io.flowset.control.view.processinstance;


import io.flowset.control.entity.batch.BatchData;
import io.flowset.control.view.batch.notification.BatchOperationNotificationSupport;
import io.jmix.flowui.Fragments;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.view.*;
import io.flowset.control.service.processinstance.ProcessInstanceService;
import org.springframework.beans.factory.annotation.Autowired;
import org.jspecify.annotations.Nullable;

import java.util.List;

@ViewController(id = "BulkActivateProcessInstanceView")
@ViewDescriptor(path = "bulk-activate-process-instance-view.xml")
public class BulkActivateProcessInstanceView extends StandardView {

    @Autowired
    protected ProcessInstanceService processInstanceService;
    @Autowired
    protected Notifications notifications;
    @Autowired
    protected Fragments fragments;

    @ViewComponent
    protected MessageBundle messageBundle;

    protected List<String> instancesIds;

    public void setInstancesIds(List<String> instancesIds) {
        this.instancesIds = instancesIds;
    }

    @Subscribe("activateAction")
    public void onActivateAction(final ActionPerformedEvent event) {
        BatchData batchData = processInstanceService.activateByIdsAsync(instancesIds);

        showBatchNotification(batchData);

        close(StandardOutcome.SAVE);
    }

    @Subscribe("cancelAction")
    public void onCancelAction(final ActionPerformedEvent event) {
        close(StandardOutcome.CLOSE);
    }

    protected void showBatchNotification(@Nullable BatchData batchData) {
        BatchOperationNotificationSupport.showBulkOperationResult(notifications, fragments, this, batchData,
                messageBundle.getMessage("bulkActivateProcessInstancesStarted"),
                messageBundle.getMessage("bulkActivateProcessInstancesCompleted"));
    }
}
