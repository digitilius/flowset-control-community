/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.externaltask.impl;

import io.flowset.control.entity.ExternalTaskData;
import io.flowset.control.entity.batch.BatchData;
import io.flowset.control.entity.filter.ExternalTaskFilter;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.service.engine.EngineServiceDelegate;
import io.flowset.control.service.externaltask.ExternalTaskLoadContext;
import io.flowset.control.service.externaltask.ExternalTaskService;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Serves {@link ExternalTaskService} for an engine type that has no Camunda external-task API (Flowable). Loads return
 * nothing, operations throw {@link EngineNotSelectedException}. The runtime tab that would call this service is hidden
 * for such engines. When no engine is selected the provider still throws, it does not use this bean.
 */
@EngineServiceDelegate
@Service("control_NoopExternalTaskService")
public class NoopExternalTaskServiceImpl implements ExternalTaskService {

    @Override
    public List<ExternalTaskData> findRunningTasks(ExternalTaskLoadContext loadContext) {
        return List.of();
    }

    @Nullable
    @Override
    public ExternalTaskData findById(String externalTaskId) {
        return null;
    }

    @Override
    public long getRunningTasksCount(@Nullable ExternalTaskFilter filter) {
        return 0;
    }

    @Override
    public void setRetries(String externalTaskId, int retries) {
        throw new EngineNotSelectedException("BPM engine not selected");
    }

    @Nullable
    @Override
    public BatchData setRetriesAsync(List<String> externalTaskIds, int retries) {
        throw new EngineNotSelectedException("BPM engine not selected");
    }

    @Override
    public String getErrorDetails(String externalTaskId) {
        return null;
    }
}
