/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One process definition returned by the Flowable Process API. Resource properties are links to deployment resources;
 * the BPMN content itself is available from the process definition {@code resourcedata} endpoint.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableProcessDefinition {

    private String id;
    private String url;
    private String key;
    private Integer version;
    private String name;
    private String description;
    private String tenantId;
    private String deploymentId;
    private String deploymentUrl;
    private String resource;
    private String diagramResource;
    private String category;
    private Boolean graphicalNotationDefined;
    private Boolean suspended;
    private Boolean startFormDefined;
}
