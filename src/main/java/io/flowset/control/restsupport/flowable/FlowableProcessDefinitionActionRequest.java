/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * Body of the Flowable process definition suspend/activate request
 * ({@code PUT /repository/process-definitions/{processDefinitionId}}). The {@code date} property is intentionally
 * omitted, so the operation always executes immediately and {@code includeProcessInstances} is always serialized.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableProcessDefinitionActionRequest {

    private String action;
    private boolean includeProcessInstances;
}
