/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.entity.cmmn;

import io.jmix.core.entity.annotation.JmixId;
import io.jmix.core.metamodel.annotation.JmixEntity;
import io.jmix.core.metamodel.annotation.JmixProperty;
import lombok.Getter;
import lombok.Setter;

@JmixEntity(name = "bpm_PlanItemInstanceData")
@Getter
@Setter
public class PlanItemInstanceData {

    @JmixId
    @JmixProperty(mandatory = true)
    protected String id;

    protected String name;

    protected String planItemDefinitionId;

    protected String planItemDefinitionType;

    protected String state;

    protected String stageInstanceId;

    protected String createTime;

    protected String startTime;

    protected String endedTime;

    protected String completedTime;

    protected String terminatedTime;

    protected String assignee;
}