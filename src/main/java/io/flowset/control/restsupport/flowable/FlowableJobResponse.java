/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One management job row returned by the Flowable Process API ({@code /management/**} job collections).
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableJobResponse {

    private String id;
    private String url;
    private String correlationId;
    private String processInstanceId;
    private String processInstanceUrl;
    private String processDefinitionId;
    private String processDefinitionUrl;
    private String executionId;
    private String executionUrl;
    private String elementId;
    private String elementName;
    private String handlerType;
    private Integer retries;
    private String exceptionMessage;
    private String dueDate;
    private String createTime;
    private String lockOwner;
    private String lockExpirationTime;
    private String tenantId;
}