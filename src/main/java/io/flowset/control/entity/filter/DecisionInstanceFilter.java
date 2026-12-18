/*
 * Copyright (c) Haulmont 2024. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.entity.filter;

import io.flowset.control.annotation.EngineProperty;
import io.flowset.control.datatype.EngineOffsetDateTimeDatatype;
import io.flowset.control.entity.engine.EngineFamily;
import io.jmix.core.entity.annotation.JmixGeneratedValue;
import io.jmix.core.entity.annotation.JmixId;
import io.jmix.core.metamodel.annotation.JmixEntity;
import io.jmix.core.metamodel.annotation.PropertyDatatype;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

@JmixEntity
@Getter
@Setter
public class DecisionInstanceFilter {

    @JmixGeneratedValue
    @JmixId
    protected UUID id;

    protected String decisionInstanceId;

    protected String decisionDefinitionKey;

    protected String decisionDefinitionId;

    @EngineProperty(supportedFamilies = EngineFamily.CAMUNDA_7)
    protected String processDefinitionId;

    @EngineProperty(supportedFamilies = EngineFamily.CAMUNDA_7)
    protected String processDefinitionKey;

    protected String processInstanceId;

    protected String activityId;

    @EngineProperty(supportedFamilies = EngineFamily.CAMUNDA_7)
    @PropertyDatatype(value = EngineOffsetDateTimeDatatype.DATATYPE_NAME)
    protected OffsetDateTime evaluatedAfter;

    @EngineProperty(supportedFamilies = EngineFamily.CAMUNDA_7)
    @PropertyDatatype(value = EngineOffsetDateTimeDatatype.DATATYPE_NAME)
    protected OffsetDateTime evaluatedBefore;
}