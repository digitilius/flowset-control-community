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

@JmixEntity(name = "bpm_CmmnDeploymentData")
@Getter
@Setter
public class CmmnDeploymentData {

    @JmixId
    @JmixProperty(mandatory = true)
    protected String id;

    protected String name;

    protected String deploymentTime;

    protected String tenantId;
}