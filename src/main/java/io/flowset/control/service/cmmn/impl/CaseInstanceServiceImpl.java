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
import io.flowset.control.service.engine.EngineOperationServiceProvider;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;

@Primary
@Service("control_CaseInstanceService")
public class CaseInstanceServiceImpl implements CaseInstanceService {

    protected final EngineOperationServiceProvider engineOperationServiceProvider;

    public CaseInstanceServiceImpl(EngineOperationServiceProvider engineOperationServiceProvider) {
        this.engineOperationServiceProvider = engineOperationServiceProvider;
    }

    @Override
    public List<CaseInstanceData> findAll(CaseInstanceLoadContext context) {
        return engineOperationServiceProvider.getCaseInstanceService().findAll(context);
    }

    @Override
    public long getCount(@Nullable CaseInstanceFilter filter) {
        return engineOperationServiceProvider.getCaseInstanceService().getCount(filter);
    }

    @Nullable
    @Override
    public CaseInstanceData getById(String caseInstanceId) {
        return engineOperationServiceProvider.getCaseInstanceService().getById(caseInstanceId);
    }

    @Override
    public List<CaseStageData> getStageOverview(String caseInstanceId) {
        return engineOperationServiceProvider.getCaseInstanceService().getStageOverview(caseInstanceId);
    }

    @Override
    public List<PlanItemInstanceData> findPlanItemInstances(String caseInstanceId) {
        return engineOperationServiceProvider.getCaseInstanceService().findPlanItemInstances(caseInstanceId);
    }

    @Override
    public List<CaseMilestoneData> findMilestones(String caseInstanceId) {
        return engineOperationServiceProvider.getCaseInstanceService().findMilestones(caseInstanceId);
    }

    @Override
    public List<VariableInstanceData> findVariables(String caseInstanceId) {
        return engineOperationServiceProvider.getCaseInstanceService().findVariables(caseInstanceId);
    }

    @Nullable
    @Override
    public byte[] getDiagramImage(String caseInstanceId) {
        return engineOperationServiceProvider.getCaseInstanceService().getDiagramImage(caseInstanceId);
    }

    @Override
    public void terminate(String caseInstanceId) {
        engineOperationServiceProvider.getCaseInstanceService().terminate(caseInstanceId);
    }

    @Override
    public CaseInstanceData startCase(CaseInstanceStartRequest request) {
        return engineOperationServiceProvider.getCaseInstanceService().startCase(request);
    }

    @Override
    public List<CmmnHumanTaskData> findHumanTasks(String caseInstanceId) {
        return engineOperationServiceProvider.getCaseInstanceService().findHumanTasks(caseInstanceId);
    }

    @Override
    public void claimHumanTask(String taskId, String assignee) {
        engineOperationServiceProvider.getCaseInstanceService().claimHumanTask(taskId, assignee);
    }

    @Override
    public void unclaimHumanTask(String taskId) {
        engineOperationServiceProvider.getCaseInstanceService().unclaimHumanTask(taskId);
    }

    @Override
    public void completeHumanTask(String taskId, @Nullable Collection<VariableInstanceData> variables) {
        engineOperationServiceProvider.getCaseInstanceService().completeHumanTask(taskId, variables);
    }
}