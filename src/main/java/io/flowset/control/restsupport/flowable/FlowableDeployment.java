/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One row of {@code GET /repository/deployments}. {@code deploymentTime} is kept as text because Flowable serializes
 * the offset both as {@code +02:00} and as {@code +0000}; parse it with {@link FlowableDateFormats#OFFSET_DATE_TIME}.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableDeployment {

    private String id;
    private String name;
    private String deploymentTime;
    private String category;
    private String url;
    private String tenantId;
}
