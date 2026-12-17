/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * Body of a Flowable REST error ({@code ErrorInfo}): {@code message} is a short status text and {@code exception}
 * is the engine exception message. This is not the Camunda {@code {type, message, code}} body.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableErrorResponse {

    private String message;
    private String exception;
}
