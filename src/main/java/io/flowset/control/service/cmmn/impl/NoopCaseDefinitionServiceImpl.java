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
import io.flowset.control.service.engine.EngineServiceDelegate;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;

@EngineServiceDelegate
@Service("control_NoopCaseDefinitionService")
public class NoopCaseDefinitionServiceImpl implements CaseDefinitionService {

    @Override
    public List<CaseDefinitionData> findLatestVersions() {
        return List.of();
    }

    @Override
    public List<CaseDefinitionData> findAll(CaseDefinitionLoadContext context) {
        return List.of();
    }

    @Override
    public long getCount(@Nullable CaseDefinitionFilter filter) {
        return 0;
    }

    @Override
    public List<CaseDefinitionData> findAllByKey(String caseDefinitionKey) {
        return List.of();
    }

    @Nullable
    @Override
    public CaseDefinitionData getById(String caseDefinitionId) {
        return null;
    }

    @Nullable
    @Override
    public String getCmmnXml(String caseDefinitionId) {
        return null;
    }

    @Nullable
    @Override
    public byte[] getDiagramImage(String caseDefinitionId) {
        return null;
    }

    @Nullable
    @Override
    public CmmnDeploymentData getCmmnDeployment(String cmmnDeploymentId) {
        return null;
    }

    @Override
    public long getCaseInstanceCount(String caseDefinitionId) {
        return 0;
    }

    @Override
    public List<CaseDefinitionData> findAllByIds(Collection<String> ids) {
        return List.of();
    }
}