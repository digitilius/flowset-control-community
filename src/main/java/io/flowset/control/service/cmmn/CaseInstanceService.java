package io.flowset.control.service.cmmn;

import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.flowset.control.entity.cmmn.CaseInstanceFilter;
import io.flowset.control.entity.cmmn.CaseMilestoneData;
import io.flowset.control.entity.cmmn.CaseStageData;
import io.flowset.control.entity.cmmn.CmmnHumanTaskData;
import io.flowset.control.entity.cmmn.PlanItemInstanceData;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.security.SecuredEntityLoad;
import io.flowset.control.security.SecuredEntityOperation;
import io.flowset.control.security.SpecificPermissions;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;

public interface CaseInstanceService {

    @SecuredEntityLoad(entityClass = CaseInstanceData.class)
    List<CaseInstanceData> findAll(CaseInstanceLoadContext context);

    @SecuredEntityLoad(entityClass = CaseInstanceData.class)
    long getCount(@Nullable CaseInstanceFilter filter);

    @Nullable
    @SecuredEntityLoad(entityClass = CaseInstanceData.class)
    CaseInstanceData getById(String caseInstanceId);

    @SecuredEntityLoad(entityClass = CaseStageData.class)
    List<CaseStageData> getStageOverview(String caseInstanceId);

    @SecuredEntityLoad(entityClass = PlanItemInstanceData.class)
    List<PlanItemInstanceData> findPlanItemInstances(String caseInstanceId);

    @SecuredEntityLoad(entityClass = CaseMilestoneData.class)
    List<CaseMilestoneData> findMilestones(String caseInstanceId);

    @SecuredEntityLoad(entityClass = VariableInstanceData.class)
    List<VariableInstanceData> findVariables(String caseInstanceId);

    @Nullable
    @SecuredEntityLoad(entityClass = CaseInstanceData.class)
    byte[] getDiagramImage(String caseInstanceId);

    @SecuredEntityOperation(specificPermission = SpecificPermissions.PROCESS_INSTANCE_TERMINATE)
    void terminate(String caseInstanceId);

    @SecuredEntityOperation(specificPermission = SpecificPermissions.PROCESS_DEFINITION_START)
    CaseInstanceData startCase(CaseInstanceStartRequest request);

    @SecuredEntityLoad(entityClass = CmmnHumanTaskData.class)
    List<CmmnHumanTaskData> findHumanTasks(String caseInstanceId);

    @SecuredEntityOperation(specificPermission = SpecificPermissions.USER_TASK_REASSIGN)
    void claimHumanTask(String taskId, String assignee);

    @SecuredEntityOperation(specificPermission = SpecificPermissions.USER_TASK_REASSIGN)
    void unclaimHumanTask(String taskId);

    @SecuredEntityOperation(specificPermission = SpecificPermissions.USER_TASK_COMPLETE)
    void completeHumanTask(String taskId, @Nullable Collection<VariableInstanceData> variables);
}