/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.cmmn.impl;

import feign.FeignException;
import feign.utils.ExceptionUtils;
import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.flowset.control.entity.cmmn.CaseInstanceFilter;
import io.flowset.control.entity.cmmn.CaseInstanceState;
import io.flowset.control.entity.cmmn.CaseMilestoneData;
import io.flowset.control.entity.cmmn.CaseStageData;
import io.flowset.control.entity.cmmn.CmmnHumanTaskData;
import io.flowset.control.entity.cmmn.PlanItemInstanceData;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.mapper.FlowableCaseInstanceMapper;
import io.flowset.control.restsupport.flowable.FlowableCaseDefinition;
import io.flowset.control.restsupport.flowable.FlowableCaseInstance;
import io.flowset.control.restsupport.flowable.FlowableCaseInstanceCreateRequest;
import io.flowset.control.restsupport.flowable.FlowableCaseStage;
import io.flowset.control.restsupport.flowable.FlowableCmmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableCmmnHistoricVariableInstance;
import io.flowset.control.restsupport.flowable.FlowableCmmnTask;
import io.flowset.control.restsupport.flowable.FlowableCmmnTaskActionRequest;
import io.flowset.control.restsupport.flowable.FlowableCmmnTaskUpdateRequest;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrors;
import io.flowset.control.restsupport.flowable.FlowableHistoricCaseInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricMilestoneInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricPlanItemInstance;
import io.flowset.control.restsupport.flowable.FlowablePlanItemInstance;
import io.flowset.control.restsupport.flowable.FlowableQueries;
import io.flowset.control.restsupport.flowable.FlowableRestVariable;
import io.flowset.control.service.cmmn.CaseInstanceLoadContext;
import io.flowset.control.service.cmmn.CaseInstanceService;
import io.flowset.control.service.cmmn.CaseInstanceStartRequest;
import io.flowset.control.service.engine.EngineServiceDelegate;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.variable.FlowableVariableUtils;
import io.jmix.core.Sort;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static io.flowset.control.util.ExceptionUtils.isConnectionError;

@EngineServiceDelegate
@Service("control_FlowableCaseInstanceService")
@Slf4j
public class FlowableCaseInstanceServiceImpl implements CaseInstanceService {

    protected static final int UNPAGED_PAGE_SIZE = 500;
    protected static final String SCOPE_TYPE_CMMN = "cmmn";
    protected static final String ACTION_CLAIM = "claim";
    protected static final String ACTION_COMPLETE = "complete";
    protected static final Map<String, String> SORT_PROPERTIES = Map.of(
            "startTime", "startTime",
            "businessKey", "businessKey");

    protected final FlowableCmmnClientFactory cmmnClientFactory;
    protected final EngineTenantProvider engineTenantProvider;
    protected final FlowableCaseInstanceMapper caseInstanceMapper;

    public FlowableCaseInstanceServiceImpl(FlowableCmmnClientFactory cmmnClientFactory,
                                           EngineTenantProvider engineTenantProvider,
                                           FlowableCaseInstanceMapper caseInstanceMapper) {
        this.cmmnClientFactory = cmmnClientFactory;
        this.engineTenantProvider = engineTenantProvider;
        this.caseInstanceMapper = caseInstanceMapper;
    }

    @Override
    public List<CaseInstanceData> findAll(CaseInstanceLoadContext context) {
        try {
            FlowableCmmnApiClient client = createClient();
            CaseInstanceFilter filter = context.getFilter();
            if (useRuntimeApi(filter)) {
                if (context.getFirstResult() != null && context.getMaxResults() != null) {
                    return enrichCaseDefinitionMetadata(client, loadRuntimePage(client, context));
                }
                return enrichCaseDefinitionMetadata(client,
                        mapRuntime(loadAllRuntimePages(client, filter, context.getSort())));
            }

            if (context.getFirstResult() != null && context.getMaxResults() != null) {
                FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                        context.getFirstResult(), context.getMaxResults(), context.getSort(), SORT_PROPERTIES);
                FlowableDataResponse<FlowableHistoricCaseInstance> response = loadHistoricPage(client, page, filter);
                return enrichCaseDefinitionMetadata(client, mapHistoric(response.getData()));
            }
            return enrichCaseDefinitionMetadata(client,
                    mapHistoric(loadAllHistoricPages(client, filter, context.getSort())));
        } catch (Exception e) {
            return handleListError(e, List.of());
        }
    }

    @Override
    public long getCount(@Nullable CaseInstanceFilter filter) {
        try {
            FlowableCmmnApiClient client = createClient();
            if (useRuntimeApi(filter)) {
                FlowableDataResponse<FlowableCaseInstance> response = loadRuntimePage(
                        client, FlowableQueries.list(0, 1), filter);
                return response.getTotal();
            }
            FlowableDataResponse<FlowableHistoricCaseInstance> response = loadHistoricPage(
                    client, FlowableQueries.list(0, 1), filter);
            return response.getTotal();
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load case instance count because BPM engine not selected");
                return 0;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load case instance count because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public CaseInstanceData getById(String caseInstanceId) {
        try {
            FlowableCmmnApiClient client = createClient();
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableCaseInstance runtime = getRuntimeForTenant(client, caseInstanceId, tenantId);
            if (runtime != null) {
                CaseInstanceData result = caseInstanceMapper.toCaseInstanceData(runtime);
                enrichCaseDefinitionMetadata(client, List.of(result));
                return result;
            }
            FlowableHistoricCaseInstance historic = getHistoricForTenant(client, caseInstanceId, tenantId);
            if (historic == null) {
                return null;
            }
            CaseInstanceData result = caseInstanceMapper.toCaseInstanceData(historic);
            enrichCaseDefinitionMetadata(client, List.of(result));
            return result;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load case instance by id '{}' because BPM engine not selected", caseInstanceId);
                return null;
            }
            if (isNotFound(e)) {
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable load case instance by id '{}' because of connection error: {}",
                        caseInstanceId, e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    @Override
    public List<CaseStageData> getStageOverview(String caseInstanceId) {
        try {
            FlowableCmmnApiClient client = createClient();
            if (!existsForTenant(client, caseInstanceId)) {
                return List.of();
            }
            List<FlowableCaseStage> stages = isActive(client, caseInstanceId)
                    ? bodyList(client.getCaseInstanceStageOverview(caseInstanceId))
                    : bodyList(client.getHistoricCaseInstanceStageOverview(caseInstanceId));
            if (stages == null) {
                return List.of();
            }
            return stages.stream().map(caseInstanceMapper::toCaseStageData).toList();
        } catch (Exception e) {
            return handleListError(e, List.of());
        }
    }

    @Override
    public List<PlanItemInstanceData> findPlanItemInstances(String caseInstanceId) {
        try {
            FlowableCmmnApiClient client = createClient();
            if (!existsForTenant(client, caseInstanceId)) {
                return List.of();
            }
            if (isActive(client, caseInstanceId)) {
                return mapRuntimePlanItems(loadAllRuntimePlanItemPages(client, caseInstanceId));
            }
            return mapHistoricPlanItems(loadAllHistoricPlanItemPages(client, caseInstanceId));
        } catch (Exception e) {
            return handleListError(e, List.of());
        }
    }

    @Override
    public List<CaseMilestoneData> findMilestones(String caseInstanceId) {
        try {
            FlowableCmmnApiClient client = createClient();
            if (!existsForTenant(client, caseInstanceId)) {
                return List.of();
            }
            List<FlowableHistoricMilestoneInstance> milestones = loadAllMilestonePages(client, caseInstanceId);
            return milestones.stream().map(caseInstanceMapper::toCaseMilestoneData).toList();
        } catch (Exception e) {
            return handleListError(e, List.of());
        }
    }

    @Override
    public List<VariableInstanceData> findVariables(String caseInstanceId) {
        try {
            FlowableCmmnApiClient client = createClient();
            if (!existsForTenant(client, caseInstanceId)) {
                return List.of();
            }
            if (isActive(client, caseInstanceId)) {
                List<FlowableRestVariable> variables = bodyList(client.getCaseInstanceVariables(caseInstanceId));
                if (variables == null) {
                    return List.of();
                }
                return variables.stream()
                        .filter(Objects::nonNull)
                        .map(variable -> caseInstanceMapper.fromRestVariable(variable, caseInstanceId))
                        .toList();
            }
            List<FlowableCmmnHistoricVariableInstance> rows = loadAllHistoricVariablePages(client, caseInstanceId);
            return rows.stream().map(caseInstanceMapper::fromHistoricVariable).toList();
        } catch (Exception e) {
            return handleListError(e, List.of());
        }
    }

    @Nullable
    @Override
    public byte[] getDiagramImage(String caseInstanceId) {
        try {
            FlowableCmmnApiClient client = createClient();
            if (!existsForTenant(client, caseInstanceId)) {
                return null;
            }
            String caseDefinitionId = resolveCaseDefinitionId(client, caseInstanceId);
            byte[] image = null;
            if (isActive(client, caseInstanceId)) {
                image = fetchRuntimeCaseInstanceDiagram(client, caseInstanceId);
            }
            if (image == null || image.length == 0) {
                image = fetchCaseDefinitionDiagram(client, caseDefinitionId);
            }
            return image;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable load case instance diagram by id '{}' because of connection error: {}",
                        caseInstanceId, e.getMessage());
                return null;
            }
            if (rootCause instanceof FeignException feignException && feignException.status() == 404) {
                return null;
            }
            if (isNotFound(e)) {
                return null;
            }
            throw e;
        }
    }

    @Nullable
    protected String resolveCaseDefinitionId(FlowableCmmnApiClient client, String caseInstanceId) {
        FlowableCaseInstance runtime = getRuntimeForCurrentTenant(client, caseInstanceId);
        if (runtime != null && StringUtils.isNotBlank(runtime.getCaseDefinitionId())) {
            return runtime.getCaseDefinitionId();
        }
        String tenantId = engineTenantProvider.getCurrentUserTenantId();
        FlowableHistoricCaseInstance historic = getHistoricForTenant(client, caseInstanceId, tenantId);
        return historic != null ? historic.getCaseDefinitionId() : null;
    }

    @Nullable
    protected byte[] fetchRuntimeCaseInstanceDiagram(FlowableCmmnApiClient client, String caseInstanceId) {
        try {
            ResponseEntity<byte[]> response = client.getCaseInstanceDiagram(caseInstanceId);
            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                return null;
            }
            return response.getBody();
        } catch (RuntimeException e) {
            if (isDiagramUnavailable(e)) {
                return null;
            }
            throw e;
        }
    }

    @Nullable
    protected byte[] fetchCaseDefinitionDiagram(FlowableCmmnApiClient client,
                                                @Nullable String caseDefinitionId) {
        if (StringUtils.isBlank(caseDefinitionId)) {
            return null;
        }
        try {
            ResponseEntity<byte[]> response = client.getCaseDefinitionImage(caseDefinitionId);
            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                return null;
            }
            return response.getBody();
        } catch (RuntimeException e) {
            if (isDiagramUnavailable(e)) {
                return null;
            }
            throw e;
        }
    }

    protected boolean isDiagramUnavailable(RuntimeException error) {
        Throwable rootCause = ExceptionUtils.getRootCause(error);
        if (rootCause instanceof FeignException feignException && feignException.status() == 404) {
            return true;
        }
        return isNotFound(error);
    }

    @Override
    public void terminate(String caseInstanceId) {
        try {
            FlowableCmmnApiClient client = createClient();
            if (getRuntimeForCurrentTenant(client, caseInstanceId) == null) {
                throw new IllegalStateException("Active case instance '" + caseInstanceId + "' was not found");
            }
            client.deleteCaseInstance(caseInstanceId);
        } catch (Exception e) {
            handleWriteException(e, "terminate case instance", caseInstanceId);
        }
    }

    @Override
    public CaseInstanceData startCase(CaseInstanceStartRequest request) {
        try {
            FlowableCaseInstanceCreateRequest body = new FlowableCaseInstanceCreateRequest();
            if (StringUtils.isNotBlank(request.getCaseDefinitionId())) {
                body.setCaseDefinitionId(request.getCaseDefinitionId());
            } else if (StringUtils.isNotBlank(request.getCaseDefinitionKey())) {
                body.setCaseDefinitionKey(request.getCaseDefinitionKey());
            } else {
                throw new IllegalArgumentException("Either caseDefinitionId or caseDefinitionKey must be set");
            }
            body.setBusinessKey(request.getBusinessKey());
            body.setName(request.getName());
            body.setTenantId(engineTenantProvider.getCurrentUserTenantId());
            List<FlowableRestVariable> variables = FlowableVariableUtils.createRestVariables(request.getVariables());
            if (!variables.isEmpty()) {
                body.setVariables(variables);
            }
            ResponseEntity<FlowableCaseInstance> response = createClient().createCaseInstance(body);
            FlowableCaseInstance instance = response.getBody();
            if (instance == null) {
                throw new IllegalStateException("Engine did not return a started case instance");
            }
            return caseInstanceMapper.toCaseInstanceData(instance);
        } catch (Exception e) {
            handleWriteException(e, "start case instance", null);
            throw new IllegalStateException("Unable to start case instance");
        }
    }

    @Override
    public List<CmmnHumanTaskData> findHumanTasks(String caseInstanceId) {
        try {
            FlowableCmmnApiClient client = createClient();
            if (!existsForTenant(client, caseInstanceId)) {
                return List.of();
            }
            List<FlowableCmmnTask> tasks = loadAllHumanTaskPages(client, caseInstanceId);
            return tasks.stream().map(caseInstanceMapper::toCmmnHumanTaskData).toList();
        } catch (Exception e) {
            return handleListError(e, List.of());
        }
    }

    @Override
    public void claimHumanTask(String taskId, String assignee) {
        try {
            FlowableCmmnTaskActionRequest request = new FlowableCmmnTaskActionRequest();
            request.setAction(ACTION_CLAIM);
            request.setAssignee(assignee);
            ResponseEntity<Void> response = createClient().executeCmmnTaskAction(taskId, request);
            assertSuccess(response, "claim CMMN human task", taskId);
        } catch (Exception e) {
            handleWriteException(e, "claim CMMN human task", taskId);
        }
    }

    @Override
    public void unclaimHumanTask(String taskId) {
        try {
            FlowableCmmnTaskUpdateRequest request = new FlowableCmmnTaskUpdateRequest();
            request.setAssignee(null);
            ResponseEntity<FlowableCmmnTask> response = createClient().updateCmmnTask(taskId, request);
            assertSuccess(response, "unclaim CMMN human task", taskId);
        } catch (Exception e) {
            handleWriteException(e, "unclaim CMMN human task", taskId);
        }
    }

    @Override
    public void completeHumanTask(String taskId, @Nullable Collection<VariableInstanceData> variables) {
        try {
            FlowableCmmnTaskActionRequest request = new FlowableCmmnTaskActionRequest();
            request.setAction(ACTION_COMPLETE);
            List<FlowableRestVariable> restVariables = FlowableVariableUtils.createRestVariables(variables);
            if (!restVariables.isEmpty()) {
                request.setVariables(restVariables);
            }
            ResponseEntity<Void> response = createClient().executeCmmnTaskAction(taskId, request);
            assertSuccess(response, "complete CMMN human task", taskId);
        } catch (Exception e) {
            handleWriteException(e, "complete CMMN human task", taskId);
        }
    }

    protected List<CaseInstanceData> loadRuntimePage(FlowableCmmnApiClient client, CaseInstanceLoadContext context) {
        FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                context.getFirstResult(), context.getMaxResults(), context.getSort(), SORT_PROPERTIES);
        FlowableDataResponse<FlowableCaseInstance> response = loadRuntimePage(client, page, context.getFilter());
        return mapRuntime(response.getData());
    }

    protected List<FlowableCaseInstance> loadAllRuntimePages(
            FlowableCmmnApiClient client,
            @Nullable CaseInstanceFilter filter,
            @Nullable Sort sort) {
        List<FlowableCaseInstance> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                    start, UNPAGED_PAGE_SIZE, sort, SORT_PROPERTIES);
            FlowableDataResponse<FlowableCaseInstance> response = loadRuntimePage(client, page, filter);
            List<FlowableCaseInstance> data = response.getData();
            result.addAll(data);
            if (data.isEmpty() || result.size() >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected List<FlowableHistoricCaseInstance> loadAllHistoricPages(
            FlowableCmmnApiClient client,
            @Nullable CaseInstanceFilter filter,
            @Nullable Sort sort) {
        List<FlowableHistoricCaseInstance> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                    start, UNPAGED_PAGE_SIZE, sort, SORT_PROPERTIES);
            FlowableDataResponse<FlowableHistoricCaseInstance> response = loadHistoricPage(client, page, filter);
            List<FlowableHistoricCaseInstance> data = response.getData();
            result.addAll(data);
            if (data.isEmpty() || result.size() >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected FlowableDataResponse<FlowableHistoricCaseInstance> loadHistoricPage(
            FlowableCmmnApiClient client,
            FlowableQueries.FlowableListQuery page,
            @Nullable CaseInstanceFilter filter) {
        String tenantId = engineTenantProvider.getCurrentUserTenantId();
        Boolean finished = historicFinishedFilter(filter);
        ResponseEntity<FlowableDataResponse<FlowableHistoricCaseInstance>> response =
                client.listHistoricCaseInstances(
                        textFilter(filter != null ? filter.getCaseInstanceId() : null),
                        textFilter(filter != null ? filter.getCaseDefinitionId() : null),
                        textFilter(filter != null ? filter.getCaseDefinitionKey() : null),
                        textFilter(filter != null ? filter.getBusinessKey() : null),
                        finished,
                        historicStateParam(filter),
                        textFilter(tenantId),
                        null,
                        page.start(),
                        page.size(),
                        page.sort(),
                        page.order());
        return normalize(response);
    }

    protected FlowableDataResponse<FlowableCaseInstance> loadRuntimePage(
            FlowableCmmnApiClient client,
            FlowableQueries.FlowableListQuery page,
            @Nullable CaseInstanceFilter filter) {
        String tenantId = engineTenantProvider.getCurrentUserTenantId();
        ResponseEntity<FlowableDataResponse<FlowableCaseInstance>> response = client.listCaseInstances(
                textFilter(filter != null ? filter.getCaseInstanceId() : null),
                textFilter(filter != null ? filter.getCaseDefinitionId() : null),
                textFilter(filter != null ? filter.getCaseDefinitionKey() : null),
                textFilter(filter != null ? filter.getBusinessKey() : null),
                textFilter(tenantId),
                null,
                page.start(),
                page.size(),
                page.sort(),
                page.order());
        return normalize(response);
    }

    protected List<FlowablePlanItemInstance> loadAllRuntimePlanItemPages(
            FlowableCmmnApiClient client, String caseInstanceId) {
        List<FlowablePlanItemInstance> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(start, UNPAGED_PAGE_SIZE);
            ResponseEntity<FlowableDataResponse<FlowablePlanItemInstance>> response = client.listPlanItemInstances(
                    caseInstanceId, null, null, null, null,
                    page.start(), page.size(), page.sort(), page.order());
            FlowableDataResponse<FlowablePlanItemInstance> body = normalize(response);
            List<FlowablePlanItemInstance> data = body.getData();
            result.addAll(data);
            if (data.isEmpty() || result.size() >= body.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected List<FlowableHistoricPlanItemInstance> loadAllHistoricPlanItemPages(
            FlowableCmmnApiClient client, String caseInstanceId) {
        List<FlowableHistoricPlanItemInstance> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(start, UNPAGED_PAGE_SIZE);
            ResponseEntity<FlowableDataResponse<FlowableHistoricPlanItemInstance>> response =
                    client.listHistoricPlanItemInstances(
                            caseInstanceId, null, null,
                            page.start(), page.size(), page.sort(), page.order());
            FlowableDataResponse<FlowableHistoricPlanItemInstance> body = normalize(response);
            List<FlowableHistoricPlanItemInstance> data = body.getData();
            result.addAll(data);
            if (data.isEmpty() || result.size() >= body.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected List<FlowableHistoricMilestoneInstance> loadAllMilestonePages(
            FlowableCmmnApiClient client, String caseInstanceId) {
        List<FlowableHistoricMilestoneInstance> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(start, UNPAGED_PAGE_SIZE);
            ResponseEntity<FlowableDataResponse<FlowableHistoricMilestoneInstance>> response =
                    client.listHistoricMilestoneInstances(
                            caseInstanceId, page.start(), page.size(), page.sort(), page.order());
            FlowableDataResponse<FlowableHistoricMilestoneInstance> body = normalize(response);
            List<FlowableHistoricMilestoneInstance> data = body.getData();
            result.addAll(data);
            if (data.isEmpty() || result.size() >= body.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected List<FlowableCmmnHistoricVariableInstance> loadAllHistoricVariablePages(
            FlowableCmmnApiClient client, String caseInstanceId) {
        List<FlowableCmmnHistoricVariableInstance> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(start, UNPAGED_PAGE_SIZE);
            ResponseEntity<FlowableDataResponse<FlowableCmmnHistoricVariableInstance>> response =
                    client.listHistoricVariableInstances(
                            caseInstanceId, page.start(), page.size(), page.sort(), page.order());
            FlowableDataResponse<FlowableCmmnHistoricVariableInstance> body = normalize(response);
            List<FlowableCmmnHistoricVariableInstance> data = body.getData();
            result.addAll(data);
            if (data.isEmpty() || result.size() >= body.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected List<FlowableCmmnTask> loadAllHumanTaskPages(FlowableCmmnApiClient client, String caseInstanceId) {
        List<FlowableCmmnTask> result = new ArrayList<>();
        int start = 0;
        String tenantId = engineTenantProvider.getCurrentUserTenantId();
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(start, UNPAGED_PAGE_SIZE);
            ResponseEntity<FlowableDataResponse<FlowableCmmnTask>> response = client.listCmmnTasks(
                    null,
                    null,
                    caseInstanceId,
                    null,
                    textFilter(tenantId),
                    page.start(),
                    page.size(),
                    page.sort(),
                    page.order());
            FlowableDataResponse<FlowableCmmnTask> body = normalize(response);
            List<FlowableCmmnTask> data = body.getData();
            result.addAll(data);
            if (data.isEmpty() || result.size() >= body.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected boolean isActive(FlowableCmmnApiClient client, String caseInstanceId) {
        return getRuntimeForCurrentTenant(client, caseInstanceId) != null;
    }

    protected boolean existsForTenant(FlowableCmmnApiClient client, String caseInstanceId) {
        String tenantId = engineTenantProvider.getCurrentUserTenantId();
        return getRuntimeForTenant(client, caseInstanceId, tenantId) != null
                || getHistoricForTenant(client, caseInstanceId, tenantId) != null;
    }

    @Nullable
    protected FlowableCaseInstance getRuntimeForCurrentTenant(FlowableCmmnApiClient client, String caseInstanceId) {
        return getRuntimeForTenant(client, caseInstanceId, engineTenantProvider.getCurrentUserTenantId());
    }

    @Nullable
    protected FlowableCaseInstance getRuntimeForTenant(FlowableCmmnApiClient client,
                                                       String caseInstanceId,
                                                       @Nullable String tenantId) {
        try {
            ResponseEntity<FlowableCaseInstance> response = client.getCaseInstance(caseInstanceId);
            FlowableCaseInstance body = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || body == null) {
                return null;
            }
            if (tenantId != null && !tenantId.equals(blankToNull(body.getTenantId()))) {
                return null;
            }
            return body;
        } catch (RuntimeException e) {
            if (isNotFound(e)) {
                return null;
            }
            throw e;
        }
    }

    @Nullable
    protected FlowableHistoricCaseInstance getHistoricForTenant(FlowableCmmnApiClient client,
                                                                 String caseInstanceId,
                                                                 @Nullable String tenantId) {
        try {
            ResponseEntity<FlowableHistoricCaseInstance> response = client.getHistoricCaseInstance(caseInstanceId);
            FlowableHistoricCaseInstance body = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || body == null) {
                return null;
            }
            if (tenantId != null && !tenantId.equals(blankToNull(body.getTenantId()))) {
                return null;
            }
            return body;
        } catch (RuntimeException e) {
            if (isNotFound(e)) {
                return null;
            }
            throw e;
        }
    }

    protected boolean useRuntimeApi(@Nullable CaseInstanceFilter filter) {
        return resolveStateFilter(filter) == CaseInstanceState.ACTIVE;
    }

    @Nullable
    protected Boolean historicFinishedFilter(@Nullable CaseInstanceFilter filter) {
        CaseInstanceState state = resolveStateFilter(filter);
        if (state == CaseInstanceState.COMPLETED || state == CaseInstanceState.TERMINATED) {
            return Boolean.TRUE;
        }
        if (filter != null && Boolean.FALSE.equals(filter.getActiveOnly())) {
            return Boolean.TRUE;
        }
        return null;
    }

    @Nullable
    protected String historicStateParam(@Nullable CaseInstanceFilter filter) {
        CaseInstanceState state = resolveStateFilter(filter);
        if (state == CaseInstanceState.COMPLETED) {
            return "completed";
        }
        if (state == CaseInstanceState.TERMINATED) {
            return "terminated";
        }
        return null;
    }

    @Nullable
    protected CaseInstanceState resolveStateFilter(@Nullable CaseInstanceFilter filter) {
        if (filter == null) {
            return null;
        }
        if (filter.getInstanceState() != null) {
            return filter.getInstanceState();
        }
        if (Boolean.TRUE.equals(filter.getActiveOnly())) {
            return CaseInstanceState.ACTIVE;
        }
        return null;
    }

    protected List<CaseInstanceData> mapRuntime(@Nullable List<FlowableCaseInstance> instances) {
        if (instances == null) {
            return List.of();
        }
        return instances.stream().map(caseInstanceMapper::toCaseInstanceData).toList();
    }

    protected List<CaseInstanceData> mapHistoric(@Nullable List<FlowableHistoricCaseInstance> instances) {
        if (instances == null) {
            return List.of();
        }
        return instances.stream().map(caseInstanceMapper::toCaseInstanceData).toList();
    }

    protected List<CaseInstanceData> enrichCaseDefinitionMetadata(FlowableCmmnApiClient client,
                                                                  List<CaseInstanceData> instances) {
        if (instances.isEmpty()) {
            return instances;
        }
        Set<String> definitionIdsToResolve = new LinkedHashSet<>();
        for (CaseInstanceData instance : instances) {
            if (StringUtils.isBlank(instance.getCaseDefinitionKey())
                    && StringUtils.isNotBlank(instance.getCaseDefinitionId())) {
                definitionIdsToResolve.add(instance.getCaseDefinitionId());
            }
        }
        if (definitionIdsToResolve.isEmpty()) {
            return instances;
        }
        String tenantId = engineTenantProvider.getCurrentUserTenantId();
        Map<String, FlowableCaseDefinition> definitionsById = new HashMap<>();
        for (String definitionId : definitionIdsToResolve) {
            FlowableCaseDefinition definition = loadCaseDefinitionQuietly(client, definitionId, tenantId);
            if (definition != null) {
                definitionsById.put(definitionId, definition);
            }
        }
        for (CaseInstanceData instance : instances) {
            if (StringUtils.isNotBlank(instance.getCaseDefinitionKey())
                    || StringUtils.isBlank(instance.getCaseDefinitionId())) {
                continue;
            }
            FlowableCaseDefinition definition = definitionsById.get(instance.getCaseDefinitionId());
            if (definition == null) {
                continue;
            }
            applyCaseDefinitionMetadata(instance, definition);
        }
        return instances;
    }

    protected void applyCaseDefinitionMetadata(CaseInstanceData instance, FlowableCaseDefinition definition) {
        if (StringUtils.isNotBlank(definition.getKey())) {
            instance.setCaseDefinitionKey(definition.getKey());
        }
        if (instance.getCaseDefinitionVersion() == null && definition.getVersion() != null) {
            instance.setCaseDefinitionVersion(definition.getVersion());
        }
        if (StringUtils.isBlank(instance.getCaseDefinitionName()) && StringUtils.isNotBlank(definition.getName())) {
            instance.setCaseDefinitionName(definition.getName());
        }
    }

    @Nullable
    protected FlowableCaseDefinition loadCaseDefinitionQuietly(FlowableCmmnApiClient client,
                                                               String caseDefinitionId,
                                                               @Nullable String tenantId) {
        try {
            return getCaseDefinitionForTenant(client, caseDefinitionId, tenantId);
        } catch (RuntimeException e) {
            log.debug("Unable to resolve case definition '{}' for instance list: {}",
                    caseDefinitionId, e.getMessage());
            return null;
        }
    }

    @Nullable
    protected FlowableCaseDefinition getCaseDefinitionForTenant(FlowableCmmnApiClient client,
                                                                  String caseDefinitionId,
                                                                  @Nullable String tenantId) {
        try {
            ResponseEntity<FlowableCaseDefinition> response = client.getCaseDefinition(caseDefinitionId);
            FlowableCaseDefinition definition = response != null ? response.getBody() : null;
            if (response == null || !response.getStatusCode().is2xxSuccessful() || definition == null) {
                return null;
            }
            if (tenantId != null && !tenantId.equals(blankToNull(definition.getTenantId()))) {
                return null;
            }
            return definition;
        } catch (RuntimeException e) {
            if (isNotFound(e)) {
                return null;
            }
            throw e;
        }
    }

    protected List<PlanItemInstanceData> mapRuntimePlanItems(List<FlowablePlanItemInstance> items) {
        return items.stream().map(caseInstanceMapper::toPlanItemInstanceData).toList();
    }

    protected List<PlanItemInstanceData> mapHistoricPlanItems(List<FlowableHistoricPlanItemInstance> items) {
        return items.stream().map(caseInstanceMapper::toPlanItemInstanceData).toList();
    }

    protected <T> FlowableDataResponse<T> normalize(ResponseEntity<FlowableDataResponse<T>> response) {
        FlowableDataResponse<T> body = response.getBody();
        if (body == null) {
            body = new FlowableDataResponse<>();
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    @Nullable
    protected <T> List<T> bodyList(@Nullable ResponseEntity<List<T>> response) {
        if (response == null || !response.getStatusCode().is2xxSuccessful()) {
            return null;
        }
        return response.getBody();
    }

    protected FlowableCmmnApiClient createClient() {
        return cmmnClientFactory.createClient();
    }

    protected <T> T handleListError(Exception e, T emptyResult) {
        Throwable rootCause = ExceptionUtils.getRootCause(e);
        if (rootCause instanceof EngineNotSelectedException) {
            log.warn("Unable to load case instances because BPM engine not selected");
            return emptyResult;
        }
        if (isConnectionError(rootCause)) {
            log.error("Unable to load case instances because of connection error: {}", e.getMessage());
            throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
        }
        throw e instanceof RuntimeException runtime ? runtime : new RuntimeException(e);
    }

    protected void handleWriteException(Exception e, String action, @Nullable String id) {
        Throwable rootCause = ExceptionUtils.getRootCause(e);
        if (isConnectionError(rootCause)) {
            log.error("Unable to {} '{}' because of connection error: {}", action, id, e.getMessage());
            throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
        }
        if (e instanceof RuntimeException runtime) {
            throw runtime;
        }
        throw new RuntimeException(e);
    }

    protected void assertSuccess(@Nullable ResponseEntity<?> response, String action, String taskId) {
        if (response == null || response.getStatusCode() == null || !response.getStatusCode().is2xxSuccessful()) {
            throw new IllegalStateException("Unable to " + action + " '" + taskId + "' because the engine returned "
                    + (response != null ? response.getStatusCode() : null));
        }
    }

    @Nullable
    protected String blankToNull(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? value : null;
    }

    @Nullable
    protected String textFilter(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? value : null;
    }

    protected boolean isNotFound(Throwable error) {
        return FlowableFeignErrors.isNotFound(error);
    }
}