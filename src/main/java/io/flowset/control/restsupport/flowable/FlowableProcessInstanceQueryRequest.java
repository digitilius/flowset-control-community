/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.Setter;

import java.util.Set;

/**
 * Body of the Flowable runtime process instance query ({@code POST /query/process-instances}).
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class FlowableProcessInstanceQueryRequest {

    private String processInstanceId;
    private Set<String> processInstanceIds;
    private String processDefinitionId;
    private String processDefinitionKey;
    private String processBusinessKeyLike;
    private Boolean suspended;
    private Set<String> activeActivityIds;
    private String tenantId;
    private String deploymentId;
}
