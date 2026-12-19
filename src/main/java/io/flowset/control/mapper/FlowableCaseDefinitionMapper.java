/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.cmmn.CaseDefinitionData;
import io.flowset.control.entity.cmmn.CmmnDeploymentData;
import io.flowset.control.restsupport.flowable.FlowableCaseDefinition;
import io.flowset.control.restsupport.flowable.FlowableCmmnDeployment;
import io.jmix.core.Metadata;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ObjectFactory;
import org.springframework.beans.factory.annotation.Autowired;

@Mapper(componentModel = "spring")
public abstract class FlowableCaseDefinitionMapper {

    @Autowired
    protected Metadata metadata;

    @Mapping(target = "id", source = "id")
    @Mapping(target = "caseDefinitionId", source = "id")
    @Mapping(target = "resourceName", source = "resource")
    @Mapping(target = "hasGraphicalNotation", source = "graphicalNotationDefined")
    @Mapping(target = "tenantId", expression = "java(normalizeTenantId(source.getTenantId()))")
    public abstract CaseDefinitionData toCaseDefinitionData(FlowableCaseDefinition source);

    @Mapping(target = "tenantId", expression = "java(normalizeTenantId(source.getTenantId()))")
    public abstract CmmnDeploymentData toCmmnDeploymentData(FlowableCmmnDeployment source);

    @ObjectFactory
    protected CaseDefinitionData createCaseDefinitionData() {
        return metadata.create(CaseDefinitionData.class);
    }

    @ObjectFactory
    protected CmmnDeploymentData createCmmnDeploymentData() {
        return metadata.create(CmmnDeploymentData.class);
    }

    @Nullable
    protected String normalizeTenantId(@Nullable String tenantId) {
        return StringUtils.isNotBlank(tenantId) ? tenantId : null;
    }
}