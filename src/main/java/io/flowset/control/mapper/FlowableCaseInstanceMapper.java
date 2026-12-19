/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.flowset.control.entity.cmmn.CaseInstanceState;
import io.flowset.control.entity.cmmn.CaseMilestoneData;
import io.flowset.control.entity.cmmn.CaseStageData;
import io.flowset.control.entity.cmmn.CmmnHumanTaskData;
import io.flowset.control.entity.cmmn.PlanItemInstanceData;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.restsupport.flowable.FlowableCaseInstance;
import io.flowset.control.restsupport.flowable.FlowableCaseStage;
import io.flowset.control.restsupport.flowable.FlowableCmmnHistoricVariableInstance;
import io.flowset.control.restsupport.flowable.FlowableCmmnTask;
import io.flowset.control.restsupport.flowable.FlowableHistoricCaseInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricMilestoneInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricPlanItemInstance;
import io.flowset.control.restsupport.flowable.FlowablePlanItemInstance;
import io.flowset.control.restsupport.flowable.FlowableRestVariable;
import io.jmix.core.Metadata;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.mapstruct.AfterMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ObjectFactory;
import org.springframework.beans.factory.annotation.Autowired;

@Mapper(componentModel = "spring")
public abstract class FlowableCaseInstanceMapper {

    @Autowired
    protected Metadata metadata;

    @Mapping(target = "id", source = "id")
    @Mapping(target = "caseInstanceId", source = "id")
    @Mapping(target = "caseDefinitionKey", ignore = true)
    @Mapping(target = "caseDefinitionVersion", ignore = true)
    @Mapping(target = "instanceState", expression = "java(mapRuntimeState(source))")
    @Mapping(target = "active", constant = "true")
    @Mapping(target = "endTime", ignore = true)
    @Mapping(target = "tenantId", expression = "java(normalizeTenantId(source.getTenantId()))")
    public abstract CaseInstanceData toCaseInstanceData(FlowableCaseInstance source);

    @Mapping(target = "id", source = "id")
    @Mapping(target = "caseInstanceId", source = "id")
    @Mapping(target = "caseDefinitionKey", ignore = true)
    @Mapping(target = "caseDefinitionVersion", ignore = true)
    @Mapping(target = "instanceState", expression = "java(mapHistoricState(source))")
    @Mapping(target = "active", expression = "java(isHistoricActive(source))")
    @Mapping(target = "tenantId", expression = "java(normalizeTenantId(source.getTenantId()))")
    public abstract CaseInstanceData toCaseInstanceData(FlowableHistoricCaseInstance source);

    public abstract CaseStageData toCaseStageData(FlowableCaseStage source);

    @Mapping(target = "startTime", source = "createTime")
    public abstract PlanItemInstanceData toPlanItemInstanceData(FlowablePlanItemInstance source);

    @Mapping(target = "startTime", source = "createTime")
    public abstract PlanItemInstanceData toPlanItemInstanceData(FlowableHistoricPlanItemInstance source);

    public abstract CaseMilestoneData toCaseMilestoneData(FlowableHistoricMilestoneInstance source);

    @Mapping(target = "caseInstanceId", expression = "java(scopeCaseInstanceId(source))")
    public abstract CmmnHumanTaskData toCmmnHumanTaskData(FlowableCmmnTask source);

    @AfterMapping
    protected void enrichRuntimeDefinitionFields(@Nullable FlowableCaseInstance source,
                                                   @MappingTarget CaseInstanceData target) {
        if (source != null) {
            applyParsedDefinitionId(target, source.getCaseDefinitionId());
        }
    }

    @AfterMapping
    protected void enrichHistoricDefinitionFields(@Nullable FlowableHistoricCaseInstance source,
                                                  @MappingTarget CaseInstanceData target) {
        if (source != null) {
            applyParsedDefinitionId(target, source.getCaseDefinitionId());
        }
    }

    protected void applyParsedDefinitionId(CaseInstanceData target, @Nullable String caseDefinitionId) {
        ParsedDefinitionId parsed = parseDefinitionId(caseDefinitionId);
        if (parsed == null) {
            return;
        }
        if (StringUtils.isBlank(target.getCaseDefinitionKey())) {
            target.setCaseDefinitionKey(parsed.key());
        }
        if (target.getCaseDefinitionVersion() == null) {
            target.setCaseDefinitionVersion(parsed.version());
        }
    }

    @Nullable
    protected ParsedDefinitionId parseDefinitionId(@Nullable String definitionId) {
        if (StringUtils.isBlank(definitionId)) {
            return null;
        }
        String[] parts = definitionId.split(":", -1);
        if (parts.length < 3) {
            return null;
        }
        int versionPartIndex = parts.length - 2;
        int version;
        try {
            version = Integer.parseInt(parts[versionPartIndex]);
        } catch (NumberFormatException e) {
            return null;
        }
        String key = String.join(":", java.util.Arrays.copyOf(parts, versionPartIndex));
        return key.isEmpty() ? null : new ParsedDefinitionId(key, version);
    }

    protected record ParsedDefinitionId(String key, Integer version) {
    }

    @ObjectFactory
    protected CaseInstanceData createCaseInstanceData() {
        return metadata.create(CaseInstanceData.class);
    }

    @ObjectFactory
    protected CaseStageData createCaseStageData() {
        return metadata.create(CaseStageData.class);
    }

    @ObjectFactory
    protected PlanItemInstanceData createPlanItemInstanceData() {
        return metadata.create(PlanItemInstanceData.class);
    }

    @ObjectFactory
    protected CaseMilestoneData createCaseMilestoneData() {
        return metadata.create(CaseMilestoneData.class);
    }

    @ObjectFactory
    protected CmmnHumanTaskData createCmmnHumanTaskData() {
        return metadata.create(CmmnHumanTaskData.class);
    }

    @ObjectFactory
    protected VariableInstanceData createVariableInstanceData() {
        return metadata.create(VariableInstanceData.class);
    }

    public VariableInstanceData fromRestVariable(FlowableRestVariable source, String caseInstanceId) {
        VariableInstanceData target = createVariableInstanceData();
        target.setId(caseInstanceId + ":" + source.getName());
        target.setName(source.getName());
        target.setType(source.getType());
        target.setValue(source.getValue());
        return target;
    }

    public VariableInstanceData fromHistoricVariable(FlowableCmmnHistoricVariableInstance source) {
        FlowableRestVariable variable = source.getVariable();
        String caseInstanceId = source.getCaseInstanceId() != null ? source.getCaseInstanceId() : "case";
        if (variable == null) {
            VariableInstanceData empty = createVariableInstanceData();
            empty.setId(source.getId());
            return empty;
        }
        VariableInstanceData target = fromRestVariable(variable, caseInstanceId);
        if (StringUtils.isNotBlank(source.getId())) {
            target.setVariableInstanceId(source.getId());
        }
        return target;
    }

    @Nullable
    protected String normalizeTenantId(@Nullable String tenantId) {
        return StringUtils.isNotBlank(tenantId) ? tenantId : null;
    }

    @Nullable
    protected CaseInstanceState mapRuntimeState(FlowableCaseInstance source) {
        if (source.isCompleted()) {
            return CaseInstanceState.COMPLETED;
        }
        if (source.isEnded()) {
            return CaseInstanceState.TERMINATED;
        }
        return CaseInstanceState.ACTIVE;
    }

    @Nullable
    protected CaseInstanceState mapHistoricState(FlowableHistoricCaseInstance source) {
        if (StringUtils.isNotBlank(source.getState())) {
            CaseInstanceState state = CaseInstanceState.fromId(source.getState());
            if (state != null) {
                return state;
            }
            if ("completed".equalsIgnoreCase(source.getState())) {
                return CaseInstanceState.COMPLETED;
            }
            if ("terminated".equalsIgnoreCase(source.getState())) {
                return CaseInstanceState.TERMINATED;
            }
            if ("active".equalsIgnoreCase(source.getState())) {
                return CaseInstanceState.ACTIVE;
            }
        }
        if (StringUtils.isNotBlank(source.getEndTime())) {
            return CaseInstanceState.COMPLETED;
        }
        return CaseInstanceState.ACTIVE;
    }

    protected boolean isHistoricActive(FlowableHistoricCaseInstance source) {
        return StringUtils.isBlank(source.getEndTime());
    }

    @Nullable
    protected String scopeCaseInstanceId(FlowableCmmnTask source) {
        if (StringUtils.isNotBlank(source.getCaseInstanceId())) {
            return source.getCaseInstanceId();
        }
        return source.getScopeId();
    }
}