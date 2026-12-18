/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.decisiondefinition.DecisionDefinitionData;
import io.flowset.control.restsupport.flowable.FlowableDecision;
import io.jmix.core.Metadata;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.springframework.beans.factory.annotation.Autowired;

@Mapper(componentModel = "spring")
public abstract class FlowableDecisionDefinitionMapper {

    @Autowired
    protected Metadata metadata;

    @Mapping(target = "id", source = "id")
    @Mapping(target = "decisionDefinitionId", source = "id")
    @Mapping(target = "tenantId", expression = "java(normalizeTenantId(source.getTenantId()))")
    @Mapping(target = "versionTag", ignore = true)
    @Mapping(target = "historyTimeToLive", ignore = true)
    @Mapping(target = "decisionRequirementsDefinitionId", ignore = true)
    @Mapping(target = "decisionRequirementsDefinitionKey", ignore = true)
    public abstract DecisionDefinitionData toDecisionDefinitionData(FlowableDecision source);

    protected DecisionDefinitionData targetClassFactory() {
        return metadata.create(DecisionDefinitionData.class);
    }

    @Nullable
    protected String normalizeTenantId(@Nullable String tenantId) {
        return StringUtils.isNotBlank(tenantId) ? tenantId : null;
    }
}