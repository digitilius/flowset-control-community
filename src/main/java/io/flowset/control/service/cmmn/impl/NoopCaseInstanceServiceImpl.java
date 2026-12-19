/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.cmmn.impl;

import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.flowset.control.entity.cmmn.CaseInstanceFilter;
import io.flowset.control.entity.cmmn.CaseMilestoneData;
import io.flowset.control.entity.cmmn.CaseStageData;
import io.flowset.control.entity.cmmn.CmmnHumanTaskData;
import io.flowset.control.entity.cmmn.PlanItemInstanceData;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.service.cmmn.CaseInstanceLoadContext;
import io.flowset.control.service.cmmn.CaseInstanceService;
import io.flowset.control.service.cmmn.CaseInstanceStartRequest;
import io.flowset.control.service.engine.EngineServiceDelegate;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;

@EngineServiceDelegate
@Service("control_NoopCaseInstanceService")
public class NoopCaseInstanceServiceImpl implements CaseInstanceService {

    @Override
    public List<CaseInstanceData> findAll(CaseInstanceLoadContext context) {
        return List.of();
    }

    @Override
    public long getCount(@Nullable CaseInstanceFilter filter) {
        return 0;
    }

    @Nullable
    @Override
    public CaseInstanceData getById(String caseInstanceId) {
        return null;
    }

    @Override
    public List<CaseStageData> getStageOverview(String caseInstanceId) {
        return List.of();
    }

    @Override
    public List<PlanItemInstanceData> findPlanItemInstances(String caseInstanceId) {
        return List.of();
    }

    @Override
    public List<CaseMilestoneData> findMilestones(String caseInstanceId) {
        return List.of();
    }

    @Override
    public List<VariableInstanceData> findVariables(String caseInstanceId) {
        return List.of();
    }

    @Nullable
    @Override
    public byte[] getDiagramImage(String caseInstanceId) {
        return null;
    }

    @Override
    public void terminate(String caseInstanceId) {
        // no-op
    }

    @Override
    public CaseInstanceData startCase(CaseInstanceStartRequest request) {
        throw new UnsupportedOperationException("CMMN is not supported for the selected engine");
    }

    @Override
    public List<CmmnHumanTaskData> findHumanTasks(String caseInstanceId) {
        return List.of();
    }

    @Override
    public void claimHumanTask(String taskId, String assignee) {
        // no-op
    }

    @Override
    public void unclaimHumanTask(String taskId) {
        // no-op
    }

    @Override
    public void completeHumanTask(String taskId, @Nullable Collection<VariableInstanceData> variables) {
        // no-op
    }
}