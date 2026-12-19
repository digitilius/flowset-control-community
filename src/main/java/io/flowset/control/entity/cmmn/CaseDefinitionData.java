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

@JmixEntity(name = "bpm_CaseDefinitionData")
@Getter
@Setter
public class CaseDefinitionData {

    @JmixId
    @JmixProperty(mandatory = true)
    protected String id;

    protected String caseDefinitionId;

    protected String name;

    protected String key;

    protected String category;

    protected String description;

    protected String deploymentId;

    protected String resourceName;

    protected String tenantId;

    protected Integer version;

    protected Boolean hasGraphicalNotation;
}