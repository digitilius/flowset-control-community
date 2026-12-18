/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One decision definition row from {@code GET /dmn-repository/decisions}.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableDecision {

    private String id;
    private String url;
    private String key;
    private Integer version;
    private String name;
    private String description;
    private String category;
    private String deploymentId;
    private String deploymentUrl;
    private String resourceName;
    private String tenantId;
    private String decisionType;
}