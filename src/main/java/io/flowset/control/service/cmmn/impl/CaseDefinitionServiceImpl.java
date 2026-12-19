/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.cmmn.impl;

import io.flowset.control.entity.cmmn.CaseDefinitionData;
import io.flowset.control.entity.cmmn.CaseDefinitionFilter;
import io.flowset.control.entity.cmmn.CmmnDeploymentData;
import io.flowset.control.service.cmmn.CaseDefinitionLoadContext;
import io.flowset.control.service.cmmn.CaseDefinitionService;
import io.flowset.control.service.engine.EngineOperationServiceProvider;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;

@Primary
@Service("control_CaseDefinitionService")
public class CaseDefinitionServiceImpl implements CaseDefinitionService {

    protected final EngineOperationServiceProvider engineOperationServiceProvider;

    public CaseDefinitionServiceImpl(EngineOperationServiceProvider engineOperationServiceProvider) {
        this.engineOperationServiceProvider = engineOperationServiceProvider;
    }

    @Override
    public List<CaseDefinitionData> findLatestVersions() {
        return engineOperationServiceProvider.getCaseDefinitionService().findLatestVersions();
    }

    @Override
    public List<CaseDefinitionData> findAll(CaseDefinitionLoadContext context) {
        return engineOperationServiceProvider.getCaseDefinitionService().findAll(context);
    }

    @Override
    public long getCount(@Nullable CaseDefinitionFilter filter) {
        return engineOperationServiceProvider.getCaseDefinitionService().getCount(filter);
    }

    @Override
    public List<CaseDefinitionData> findAllByKey(String caseDefinitionKey) {
        return engineOperationServiceProvider.getCaseDefinitionService().findAllByKey(caseDefinitionKey);
    }

    @Nullable
    @Override
    public CaseDefinitionData getById(String caseDefinitionId) {
        return engineOperationServiceProvider.getCaseDefinitionService().getById(caseDefinitionId);
    }

    @Override
    public String getCmmnXml(String caseDefinitionId) {
        return engineOperationServiceProvider.getCaseDefinitionService().getCmmnXml(caseDefinitionId);
    }

    @Nullable
    @Override
    public byte[] getDiagramImage(String caseDefinitionId) {
        return engineOperationServiceProvider.getCaseDefinitionService().getDiagramImage(caseDefinitionId);
    }

    @Nullable
    @Override
    public CmmnDeploymentData getCmmnDeployment(String cmmnDeploymentId) {
        return engineOperationServiceProvider.getCaseDefinitionService().getCmmnDeployment(cmmnDeploymentId);
    }

    @Override
    public long getCaseInstanceCount(String caseDefinitionId) {
        return engineOperationServiceProvider.getCaseDefinitionService().getCaseInstanceCount(caseDefinitionId);
    }

    @Override
    public List<CaseDefinitionData> findAllByIds(Collection<String> ids) {
        return engineOperationServiceProvider.getCaseDefinitionService().findAllByIds(ids);
    }
}