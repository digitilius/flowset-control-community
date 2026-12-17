package io.flowset.control.view.incidentdata;

import com.vaadin.flow.component.html.Span;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.component.formlayout.JmixFormLayout;
import io.jmix.flowui.component.textfield.TypedTextField;
import io.jmix.flowui.component.validation.ValidationErrors;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.view.*;
import io.flowset.control.entity.engine.EngineType;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.job.JobService;
import org.springframework.beans.factory.annotation.Autowired;

@ViewController(id = "RetryJobView")
@ViewDescriptor(path = "retry-job-view.xml")
public class RetryJobView extends StandardView {

    @Autowired
    protected ViewValidation viewValidation;
    @ViewComponent
    protected JmixFormLayout form;
    @ViewComponent
    protected TypedTextField<Integer> retriesField;
    @ViewComponent
    protected Span flowableRetryNote;
    @Autowired
    protected JobService jobService;
    @Autowired
    protected EngineService engineService;
    @Autowired
    protected Notifications notifications;

    @ViewComponent
    protected MessageBundle messageBundle;

    protected String jobId;

    public void setJobId(String jobId) {
        this.jobId = jobId;
    }

    @Subscribe
    public void onBeforeShow(final BeforeShowEvent event) {
        boolean customRetries = isCustomRetriesAvailableByEngineType();
        retriesField.setTypedValue(1);
        retriesField.setVisible(customRetries);
        retriesField.setRequired(customRetries);
        flowableRetryNote.setVisible(!customRetries);
    }

    @Subscribe("retryAction")
    public void onRetryAction(final ActionPerformedEvent event) {
        ValidationErrors validationErrors = viewValidation.validateUiComponents(form);
        if (!validationErrors.isEmpty()) {
            viewValidation.showValidationErrors(validationErrors);
            return;
        }

        int retries = isCustomRetriesAvailableByEngineType()
                ? retriesField.getTypedValue() != null ? retriesField.getTypedValue() : 1
                : 1;
        jobService.setJobRetries(jobId, retries);

        notifications.create(messageBundle.getMessage("jobRetriesUpdated"))
                .withType(Notifications.Type.SUCCESS)
                .show();

        close(StandardOutcome.SAVE);
    }

    @Subscribe("cancelAction")
    public void onCancelAction(final ActionPerformedEvent event) {
        close(StandardOutcome.CLOSE);
    }

    protected boolean isCustomRetriesAvailableByEngineType() {
        EngineType selectedEngineType = engineService.getSelectedEngineType();
        return selectedEngineType == null || selectedEngineType.supportsCustomJobRetries();
    }
}