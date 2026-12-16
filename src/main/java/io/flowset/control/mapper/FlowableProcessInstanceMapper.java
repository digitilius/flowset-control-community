/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.processinstance.RuntimeProcessInstanceData;
import io.flowset.control.restsupport.flowable.FlowableProcessInstance;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public abstract class FlowableProcessInstanceMapper {

    @Mapping(target = "id", source = "id")
    @Mapping(target = "instanceId", source = "id")
    @Mapping(target = "businessKey", source = "businessKey")
    @Mapping(target = "processDefinitionId", source = "processDefinitionId")
    @Mapping(target = "suspended", expression = "java(Boolean.TRUE.equals(source.getSuspended()))")
    @Mapping(target = "hasIncidents", constant = "false")
    public abstract RuntimeProcessInstanceData toRuntimeProcessInstanceData(FlowableProcessInstance source);
}
