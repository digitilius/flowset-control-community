/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * Body of {@code PUT /runtime/process-instances/{processInstanceId}} for suspend or activate.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableProcessInstanceActionRequest {

    private String action;
}