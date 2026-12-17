/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.batch.notification;

import com.vaadin.flow.component.notification.Notification;
import io.flowset.control.entity.batch.BatchData;
import io.jmix.flowui.Fragments;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.fragment.FragmentOwner;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;

/**
 * Shows either a Camunda batch-job notification (async bulk operation) or a simple success message when the engine
 * completed the bulk operation synchronously (e.g. Flowable) and returns no {@link BatchData}.
 */
public final class BatchOperationNotificationSupport {

    private BatchOperationNotificationSupport() {
    }

    public static boolean isAsyncBatchResult(@Nullable BatchData batchData) {
        return batchData != null && StringUtils.isNotBlank(batchData.getId());
    }

    public static void showBulkOperationResult(Notifications notifications,
                                               Fragments fragments,
                                               FragmentOwner owner,
                                               @Nullable BatchData batchData,
                                               String asyncBatchStartedTitle,
                                               String synchronousCompletedMessage) {
        if (isAsyncBatchResult(batchData)) {
            BatchNotificationContentFragment batchNotificationContent =
                    fragments.create(owner, BatchNotificationContentFragment.class);
            batchNotificationContent.setBatchId(batchData.getId());
            batchNotificationContent.setTitle(asyncBatchStartedTitle);

            Notification notification = notifications.create(batchNotificationContent.getContent())
                    .withCloseable(true)
                    .build();
            notification.setDuration(BatchNotificationContentFragment.DEFAULT_DURATION);
            notification.open();
            return;
        }
        notifications.create(synchronousCompletedMessage)
                .withType(Notifications.Type.SUCCESS)
                .show();
    }
}