/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Set;

/**
 * Body of the Flowable historic process instance query ({@code POST /query/historic-process-instances}).
 * Dates are ISO-8601 UTC strings so their serialization does not depend on the configured date format.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class FlowableHistoricProcessInstanceQueryRequest {

    private String processInstanceId;
    private List<String> processInstanceIds;
    private String processDefinitionId;
    private String processDefinitionKey;
    private String processBusinessKeyLike;
    private Boolean finished;
    private Set<String> activeActivityIds;
    private String startedAfter;
    private String startedBefore;
    private String finishedAfter;
    private String finishedBefore;
    private String tenantId;
}
