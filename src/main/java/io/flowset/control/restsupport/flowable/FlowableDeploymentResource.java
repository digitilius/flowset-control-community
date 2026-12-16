/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One item of {@code GET /repository/deployments/{deploymentId}/resources}. Flowable uses the resource name as the
 * {@code id}; the list response has no separate deployment identifier.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableDeploymentResource {

    private String id;
    private String url;
    private String contentUrl;
    private String mediaType;
    private String type;
}
