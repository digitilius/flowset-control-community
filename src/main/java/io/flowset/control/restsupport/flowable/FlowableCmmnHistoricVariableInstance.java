/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * One historic variable row from {@code GET /cmmn-history/historic-variable-instances}.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableCmmnHistoricVariableInstance {

    private String id;
    private String caseInstanceId;
    private String taskId;
    private String planItemInstanceId;
    private FlowableRestVariable variable;
}