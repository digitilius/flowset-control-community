/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.activity.ActivityInstanceTreeItem;
import io.flowset.control.entity.activity.ActivityShortData;
import io.flowset.control.entity.activity.HistoricActivityInstanceData;
import io.flowset.control.entity.activity.ProcessActivityStatistics;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableHistoricActivityInstance;
import io.jmix.core.Metadata;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.List;

/**
 * Maps Flowable historic and runtime activity instance responses to UI entities.
 */
@Mapper(componentModel = "spring")
public abstract class FlowableActivityMapper {

    @Autowired
    protected Metadata metadata;

    @Mapping(target = "id", expression = "java(source.getId())")
    @Mapping(target = "activityInstanceId", expression = "java(source.getId())")
    @Mapping(target = "activityId", expression = "java(source.getActivityId())")
    @Mapping(target = "activityName", expression = "java(source.getActivityName())")
    @Mapping(target = "activityType", expression = "java(source.getActivityType())")
    @Mapping(target = "processDefinitionId", expression = "java(source.getProcessDefinitionId())")
    @Mapping(target = "processInstanceId", expression = "java(source.getProcessInstanceId())")
    @Mapping(target = "executionId", expression = "java(source.getExecutionId())")
    @Mapping(target = "taskId", expression = "java(source.getTaskId())")
    @Mapping(target = "calledProcessInstanceId", expression = "java(source.getCalledProcessInstanceId())")
    @Mapping(target = "assignee", expression = "java(source.getAssignee())")
    @Mapping(target = "startTime", expression = "java(parseDateTime(source.getStartTime()))")
    @Mapping(target = "endTime", expression = "java(parseDateTime(source.getEndTime()))")
    @Mapping(target = "durationInMillis", expression = "java(source.getDurationInMillis())")
    @Mapping(target = "cancelled", ignore = true)
    @Mapping(target = "completeScope", ignore = true)
    public abstract HistoricActivityInstanceData toHistoricActivityData(FlowableHistoricActivityInstance source);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "internalId", expression = "java(source.getId())")
    @Mapping(target = "activityId", expression = "java(source.getActivityId())")
    @Mapping(target = "activityName", expression = "java(source.getActivityName())")
    @Mapping(target = "activityType", expression = "java(source.getActivityType())")
    @Mapping(target = "calledProcessInstanceId", expression = "java(source.getCalledProcessInstanceId())")
    public abstract ActivityShortData toActivityShortData(FlowableHistoricActivityInstance source);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "parentActivityInstance", ignore = true)
    @Mapping(target = "activityInstanceId", expression = "java(source.getId())")
    @Mapping(target = "activityId", expression = "java(source.getActivityId())")
    @Mapping(target = "activityName", expression = "java(source.getActivityName())")
    @Mapping(target = "activityType", expression = "java(source.getActivityType())")
    @Mapping(target = "processInstanceId", expression = "java(source.getProcessInstanceId())")
    @Mapping(target = "processDefinitionId", expression = "java(source.getProcessDefinitionId())")
    @Mapping(target = "executionIds", expression = "java(executionIds(source))")
    @Mapping(target = "transition", constant = "false")
    public abstract ActivityInstanceTreeItem toTreeItem(FlowableHistoricActivityInstance source);

    protected HistoricActivityInstanceData historicActivityClassFactory() {
        return metadata.create(HistoricActivityInstanceData.class);
    }

    protected ActivityShortData activityShortDataClassFactory() {
        return metadata.create(ActivityShortData.class);
    }

    protected ActivityInstanceTreeItem treeItemClassFactory() {
        return metadata.create(ActivityInstanceTreeItem.class);
    }

    public List<String> executionIds(@Nullable FlowableHistoricActivityInstance source) {
        if (source == null || StringUtils.isBlank(source.getExecutionId())) {
            return Collections.emptyList();
        }
        return Collections.singletonList(source.getExecutionId());
    }

    public ActivityInstanceTreeItem createRootTreeItem(String processInstanceId,
                                                       @Nullable String processDefinitionId) {
        ActivityInstanceTreeItem item = metadata.create(ActivityInstanceTreeItem.class);
        item.setParentActivityInstance(null);
        item.setActivityInstanceId(null);
        item.setActivityId(processInstanceId);
        item.setActivityName(processDefinitionId);
        item.setActivityType("processDefinition");
        item.setExecutionIds(processInstanceId != null
                ? Collections.singletonList(processInstanceId)
                : Collections.emptyList());
        item.setTransition(false);
        return item;
    }

    public ProcessActivityStatistics createStatistics(String activityId, int count) {
        ProcessActivityStatistics statistics = metadata.create(ProcessActivityStatistics.class);
        statistics.setActivityId(activityId);
        statistics.setInstanceCount(count);
        statistics.setFailedJobCount(0);
        statistics.setIncidents(Collections.emptyList());
        return statistics;
    }

    @Nullable
    public OffsetDateTime parseDateTime(@Nullable String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value, FlowableDateFormats.OFFSET_DATE_TIME)
                    .withOffsetSameInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
