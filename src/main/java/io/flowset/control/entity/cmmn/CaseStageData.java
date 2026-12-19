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

@JmixEntity(name = "bpm_CaseStageData")
@Getter
@Setter
public class CaseStageData {

    @JmixId
    @JmixProperty(mandatory = true)
    protected String id;

    protected String name;

    protected Boolean ended;

    protected String endTime;

    protected Boolean current;
}