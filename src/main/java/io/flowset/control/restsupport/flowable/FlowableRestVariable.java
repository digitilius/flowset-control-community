/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * The nested variable value of a Flowable variable instance response. Binary and serializable values are not inlined:
 * {@code value} is null and {@code valueUrl} points at the data endpoint.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableRestVariable {

    private String name;
    private String type;
    private Object value;
    private String valueUrl;
}
