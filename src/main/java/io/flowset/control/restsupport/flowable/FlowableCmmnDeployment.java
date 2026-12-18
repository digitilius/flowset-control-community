/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One CMMN deployment from {@code GET /cmmn-repository/deployments}.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableCmmnDeployment {

    private String id;
    private String name;
    private String deploymentTime;
    private String category;
    private String parentDeploymentId;
    private String url;
    private String tenantId;
}