/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.decisioninstance.impl;

import feign.utils.ExceptionUtils;
import io.flowset.control.entity.decisioninstance.HistoricDecisionInstanceShortData;
import io.flowset.control.entity.filter.DecisionInstanceFilter;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.mapper.FlowableDecisionInstanceMapper;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableDecisionAuditData;
import io.flowset.control.restsupport.flowable.FlowableDmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableFeignErrors;
import io.flowset.control.restsupport.flowable.FlowableHistoricDecisionExecution;
import io.flowset.control.restsupport.flowable.FlowableQueries;
import io.flowset.control.service.decisiondefinition.impl.FlowableDmnClientFactory;
import io.flowset.control.service.decisioninstance.DecisionInstanceLoadContext;
import io.flowset.control.service.decisioninstance.DecisionInstanceService;
import io.flowset.control.service.engine.EngineServiceDelegate;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.jmix.core.Sort;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static io.flowset.control.util.ExceptionUtils.isConnectionError;

/**
 * Flowable historic decision-instance adapter using the DMN REST history API. Inputs and outputs are loaded only in
 * {@link #getById(String)} via auditdata. Process-definition and evaluation-time filters are not supported by Flowable
 * and are ignored when set.
 */
@EngineServiceDelegate
@Service("control_FlowableDecisionInstanceService")
@Slf4j
public class FlowableDecisionInstanceServiceImpl implements DecisionInstanceService {

    protected static final int UNPAGED_PAGE_SIZE = 500;
    protected static final Map<String, String> SORT_PROPERTIES = Map.of("evaluationTime", "startTime");

    protected final FlowableDmnClientFactory dmnClientFactory;
    protected final EngineTenantProvider engineTenantProvider;
    protected final FlowableDecisionInstanceMapper decisionInstanceMapper;

    public FlowableDecisionInstanceServiceImpl(FlowableDmnClientFactory dmnClientFactory,
                                               EngineTenantProvider engineTenantProvider,
                                               FlowableDecisionInstanceMapper decisionInstanceMapper) {
        this.dmnClientFactory = dmnClientFactory;
        this.engineTenantProvider = engineTenantProvider;
        this.decisionInstanceMapper = decisionInstanceMapper;
    }

    @Override
    public List<HistoricDecisionInstanceShortData> findAllHistoryDecisionInstances(
            DecisionInstanceLoadContext loadContext) {
        try {
            warnIfUnsupportedFilters(loadContext.getFilter());
            FlowableDmnApiClient client = createClient();

            if (loadContext.getFirstResult() != null && loadContext.getMaxResults() != null) {
                FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                        loadContext.getFirstResult(), loadContext.getMaxResults(),
                        loadContext.getSort(), SORT_PROPERTIES);
                FlowableDataResponse<FlowableHistoricDecisionExecution> response = loadPage(
                        client, page, loadContext.getFilter());
                return mapList(response.getData());
            }
            return mapList(loadAllPages(client, loadContext.getFilter(), loadContext.getSort()));
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load historic DMN instances because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic DMN instances because of connection error: {}", e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public long getHistoryDecisionInstancesCount(@Nullable DecisionInstanceFilter filter) {
        try {
            warnIfUnsupportedFilters(filter);
            FlowableDataResponse<FlowableHistoricDecisionExecution> response = loadPage(
                    createClient(), FlowableQueries.list(0, 1), filter);
            return response.getTotal();
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load historic DMN instance count because BPM engine not selected");
                return 0;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load historic DMN instance count because of connection error: {}",
                        e.getMessage());
                return 0;
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public HistoricDecisionInstanceShortData getById(String decisionInstanceId) {
        try {
            FlowableDmnApiClient client = createClient();
            FlowableHistoricDecisionExecution execution =
                    getExecutionForCurrentTenant(client, decisionInstanceId);
            if (execution == null) {
                return null;
            }
            ResponseEntity<FlowableDecisionAuditData> auditResponse =
                    client.getHistoricDecisionExecutionAuditData(decisionInstanceId);
            FlowableDecisionAuditData audit = auditResponse.getBody();
            return decisionInstanceMapper.toDecisionInstance(execution, audit);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load decision instance by id '{}' because BPM engine not selected",
                        decisionInstanceId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load decision instance by id '{}' because of connection error: {}",
                        decisionInstanceId, e.getMessage());
                return null;
            }
            if (isNotFound(e)) {
                log.warn("Unable to load decision instance by id '{}' because instance does not exist",
                        decisionInstanceId);
                return null;
            }
            throw e;
        }
    }

    @Override
    public long getCountByDecisionDefinitionId(String decisionDefinitionId) {
        DecisionInstanceFilter filter = new DecisionInstanceFilter();
        filter.setDecisionDefinitionId(decisionDefinitionId);
        return getHistoryDecisionInstancesCount(filter);
    }

    @Override
    public long getCountByDecisionDefinitionKey(String decisionDefinitionKey) {
        DecisionInstanceFilter filter = new DecisionInstanceFilter();
        filter.setDecisionDefinitionKey(decisionDefinitionKey);
        return getHistoryDecisionInstancesCount(filter);
    }

    protected FlowableDmnApiClient createClient() {
        return dmnClientFactory.createClient();
    }

    protected List<FlowableHistoricDecisionExecution> loadAllPages(
            FlowableDmnApiClient client,
            @Nullable DecisionInstanceFilter filter,
            @Nullable Sort sort) {
        List<FlowableHistoricDecisionExecution> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(start, UNPAGED_PAGE_SIZE, sort,
                    SORT_PROPERTIES);
            FlowableDataResponse<FlowableHistoricDecisionExecution> response = loadPage(client, page, filter);
            List<FlowableHistoricDecisionExecution> data = response.getData();
            result.addAll(data);

            if (data.isEmpty() || result.size() >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected FlowableDataResponse<FlowableHistoricDecisionExecution> loadPage(
            FlowableDmnApiClient client,
            FlowableQueries.FlowableListQuery page,
            @Nullable DecisionInstanceFilter filter) {
        String tenantId = engineTenantProvider.getCurrentUserTenantId();
        ResponseEntity<FlowableDataResponse<FlowableHistoricDecisionExecution>> response =
                client.listHistoricDecisionExecutions(
                        textFilter(filter != null ? filter.getDecisionInstanceId() : null),
                        textFilter(filter != null ? filter.getDecisionDefinitionId() : null),
                        null,
                        textFilter(filter != null ? filter.getDecisionDefinitionKey() : null),
                        textFilter(filter != null ? filter.getActivityId() : null),
                        null,
                        textFilter(filter != null ? filter.getProcessInstanceId() : null),
                        null,
                        null,
                        null,
                        null,
                        textFilter(tenantId),
                        null,
                        page.start(),
                        page.size(),
                        page.sort(),
                        page.order());

        FlowableDataResponse<FlowableHistoricDecisionExecution> body = response.getBody();
        if (body == null) {
            body = new FlowableDataResponse<>();
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    @Nullable
    protected FlowableHistoricDecisionExecution getExecutionForCurrentTenant(
            FlowableDmnApiClient client, String decisionInstanceId) {
        return getExecutionForTenant(client, decisionInstanceId, engineTenantProvider.getCurrentUserTenantId());
    }

    @Nullable
    protected FlowableHistoricDecisionExecution getExecutionForTenant(
            FlowableDmnApiClient client,
            String decisionInstanceId,
            @Nullable String tenantId) {
        try {
            ResponseEntity<FlowableHistoricDecisionExecution> response =
                    client.getHistoricDecisionExecution(decisionInstanceId);
            FlowableHistoricDecisionExecution execution = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || execution == null) {
                return null;
            }
            if (tenantId != null && !tenantId.equals(blankToNull(execution.getTenantId()))) {
                return null;
            }
            return execution;
        } catch (RuntimeException e) {
            if (isNotFound(e)) {
                return null;
            }
            throw e;
        }
    }

    protected List<HistoricDecisionInstanceShortData> mapList(
            @Nullable List<FlowableHistoricDecisionExecution> executions) {
        if (executions == null) {
            return List.of();
        }
        return executions.stream()
                .map(decisionInstanceMapper::toDecisionInstance)
                .toList();
    }

    protected void warnIfUnsupportedFilters(@Nullable DecisionInstanceFilter filter) {
        if (filter == null) {
            return;
        }
        if (StringUtils.isNotBlank(filter.getProcessDefinitionId())
                || StringUtils.isNotBlank(filter.getProcessDefinitionKey())) {
            log.warn("Flowable DMN history does not support process definition filters; ignoring process filters");
        }
        if (filter.getEvaluatedAfter() != null || filter.getEvaluatedBefore() != null) {
            log.warn("Flowable DMN history does not support evaluation time range filters; ignoring time filters");
        }
    }

    @Nullable
    protected String textFilter(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? value : null;
    }

    @Nullable
    protected String blankToNull(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? value : null;
    }

    protected boolean isNotFound(Throwable error) {
        return FlowableFeignErrors.isNotFound(error);
    }
}