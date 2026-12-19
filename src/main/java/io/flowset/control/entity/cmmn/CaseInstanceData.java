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

@JmixEntity(name = "bpm_CaseInstanceData")
@Getter
@Setter
public class CaseInstanceData {

    @JmixId
    @JmixProperty(mandatory = true)
    protected String id;

    protected String caseInstanceId;

    protected String caseDefinitionId;

    protected String caseDefinitionKey;

    protected String caseDefinitionName;

    protected Integer caseDefinitionVersion;

    protected String businessKey;

    protected String name;

    protected String state;

    protected CaseInstanceState instanceState;

    protected Boolean active;

    protected String startTime;

    protected String endTime;

    protected String startUserId;

    protected String tenantId;
}