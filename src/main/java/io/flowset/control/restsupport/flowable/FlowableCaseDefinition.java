/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One case definition row from {@code GET /cmmn-repository/case-definitions}.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableCaseDefinition {

    private String id;
    private String url;
    private String key;
    private Integer version;
    private String name;
    private String description;
    private String category;
    private String deploymentId;
    private String deploymentUrl;
    /** Deployed CMMN resource name ({@code resource} in Flowable JSON). */
    private String resource;
    private String diagramResource;
    private String tenantId;
    private boolean graphicalNotationDefined;
    private boolean startFormDefined;
}