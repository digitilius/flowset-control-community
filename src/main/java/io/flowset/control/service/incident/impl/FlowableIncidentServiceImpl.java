/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.incident.impl;

import feign.FeignException;
import feign.utils.ExceptionUtils;
import io.flowset.control.dto.ActivityIncidentData;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.IncidentFilter;
import io.flowset.control.entity.incident.HistoricIncidentData;
import io.flowset.control.entity.incident.IncidentData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.mapper.FlowableIncidentMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableJobResponse;
import io.flowset.control.restsupport.flowable.FlowableManagementApiClient;
import io.flowset.control.restsupport.flowable.FlowableQueries;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineServiceDelegate;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.incident.IncidentLoadContext;
import io.flowset.control.service.incident.IncidentService;
import io.jmix.core.Sort;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.camunda.bpm.engine.runtime.Incident;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static io.flowset.control.util.ExceptionUtils.isConnectionError;

/**
 * Flowable incidents adapter backed by {@code /management/deadletter-jobs}. Flowable has no historic incident API;
 * resolved incidents disappear when the deadletter job is moved or deleted.
 */
@EngineServiceDelegate
@Service("control_FlowableIncidentService")
@Slf4j
public class FlowableIncidentServiceImpl implements IncidentService {

    protected static final int UNPAGED_PAGE_SIZE = 500;

    protected static final Map<String, String> SORT_PROPERTIES = Map.of(
            "id", "id",
            "incidentId", "id",
            "timestamp", "createTime",
            "createTime", "createTime",
            "executionId", "executionId",
            "processInstanceId", "processInstanceId",
            "processDefinitionId", "processDefinitionId",
            "retries", "retries",
            "tenantId", "tenantId");

    protected final EngineService engineService;
    protected final FeignClientProvider feignClientProvider;
    protected final EngineAuthenticator engineAuthenticator;
    protected final FlowableFeignErrorDecoder errorDecoder;
    protected final EngineTenantProvider engineTenantProvider;
    protected final FlowableIncidentMapper incidentMapper;

    public FlowableIncidentServiceImpl(EngineService engineService,
                                       FeignClientProvider feignClientProvider,
                                       EngineAuthenticator engineAuthenticator,
                                       FlowableFeignErrorDecoder errorDecoder,
                                       EngineTenantProvider engineTenantProvider,
                                       FlowableIncidentMapper incidentMapper) {
        this.engineService = engineService;
        this.feignClientProvider = feignClientProvider;
        this.engineAuthenticator = engineAuthenticator;
        this.errorDecoder = errorDecoder;
        this.engineTenantProvider = engineTenantProvider;
        this.incidentMapper = incidentMapper;
    }

    @Override
    public List<ActivityIncidentData> findRuntimeIncidents(String processInstanceId) {
        try {
            if (StringUtils.isBlank(processInstanceId)) {
                return List.of();
            }
            IncidentFilter filter = new IncidentFilter();
            filter.setProcessInstanceId(processInstanceId);
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            List<FlowableJobResponse> rows = loadAllDeadletterRows(createClient(), filter, tenantId);
            return rows.stream()
                    .filter(row -> StringUtils.isNotBlank(row.getElementId()))
                    .collect(Collectors.groupingBy(FlowableJobResponse::getElementId, Collectors.counting()))
                    .entrySet().stream()
                    .map(entry -> new ActivityIncidentData(entry.getKey(), entry.getValue().intValue()))
                    .toList();
        } catch (Exception e) {
            return handleLoadFailure(e, "runtime incident activity counts", List.of());
        }
    }

    @Override
    public List<IncidentData> findRuntimeIncidents(IncidentLoadContext loadContext) {
        try {
            IncidentFilter filter = loadContext.getFilter();
            if (isExcludedByIncidentType(filter)) {
                return List.of();
            }
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableManagementApiClient client = createClient();

            if (needsClientEmulation(filter, loadContext.getSort())) {
                List<IncidentData> incidents = loadAllDeadletterRows(client, filter, tenantId).stream()
                        .map(incidentMapper::toIncidentData)
                        .filter(incident -> matchesClientFilters(incident, filter))
                        .toList();
                incidents = applyClientSort(incidents, loadContext.getSort());
                return applyClientPaging(incidents, loadContext.getFirstResult(), loadContext.getMaxResults());
            }

            if (loadContext.getFirstResult() == null && loadContext.getMaxResults() == null) {
                return loadAllDeadletterRows(client, filter, tenantId).stream()
                        .map(incidentMapper::toIncidentData)
                        .toList();
            }

            FlowableQueries.FlowableListQuery page = buildListQuery(loadContext);
            FlowableDataResponse<FlowableJobResponse> response =
                    loadPage(client, filter, tenantId, page);
            List<FlowableJobResponse> data = response.getData() != null ? response.getData() : List.of();
            return data.stream().map(incidentMapper::toIncidentData).toList();
        } catch (Exception e) {
            return handleLoadFailure(e, "runtime incidents", List.of());
        }
    }

    @Override
    @Nullable
    public IncidentData findRuntimeIncidentById(String incidentId) {
        try {
            if (StringUtils.isBlank(incidentId)) {
                return null;
            }
            ResponseEntity<FlowableJobResponse> response = createClient().getDeadletterJob(incidentId);
            FlowableJobResponse body = response != null ? response.getBody() : null;
            return body != null ? incidentMapper.toIncidentData(body) : null;
        } catch (Exception e) {
            if (isNotFound(e)) {
                return null;
            }
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load runtime incident by id {} because BPM engine not selected", incidentId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load runtime incident by id '{}' because of connection error: {}",
                        incidentId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throwUnchecked(e);
            return null;
        }
    }

    @Override
    public long getRuntimeIncidentCount(@Nullable IncidentFilter filter) {
        try {
            if (isExcludedByIncidentType(filter)) {
                return 0L;
            }
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            FlowableManagementApiClient client = createClient();

            if (needsClientEmulation(filter, null)) {
                return loadAllDeadletterRows(client, filter, tenantId).stream()
                        .map(incidentMapper::toIncidentData)
                        .filter(incident -> matchesClientFilters(incident, filter))
                        .count();
            }

            FlowableDataResponse<FlowableJobResponse> page = loadPage(client, filter, tenantId,
                    FlowableQueries.list(0, 1, null, SORT_PROPERTIES));
            return page.getTotal();
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load runtime incident count because BPM engine not selected");
                return 0L;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load runtime incident count because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throwUnchecked(e);
            return 0L;
        }
    }

    @Override
    public List<HistoricIncidentData> findHistoricIncidents(IncidentLoadContext loadContext) {
        return List.of();
    }

    @Override
    public long getHistoricIncidentCount(@Nullable IncidentFilter filter) {
        return 0L;
    }

    @Override
    @Nullable
    public HistoricIncidentData findHistoricIncidentById(String id) {
        return null;
    }

    protected FlowableManagementApiClient createClient() {
        BpmEngine engine = engineService.getSelectedEngine();
        if (engine == null) {
            throw new EngineNotSelectedException("BPM engine not selected");
        }
        FeignClientCreationContext<FlowableManagementApiClient> context =
                new FeignClientCreationContext<>(FlowableManagementApiClient.class)
                        .setUrl(engine.getBaseUrl())
                        .setErrorDecoder(errorDecoder)
                        .setRequestInterceptor(engineAuthenticator.createLockAwareAuthInterceptor(engine));
        return feignClientProvider.createClient(context);
    }

    protected boolean isExcludedByIncidentType(@Nullable IncidentFilter filter) {
        if (filter == null || StringUtils.isBlank(filter.getIncidentType())) {
            return false;
        }
        return !Incident.FAILED_JOB_HANDLER_TYPE.equals(filter.getIncidentType());
    }

    protected boolean needsClientEmulation(@Nullable IncidentFilter filter, @Nullable Sort sort) {
        if (filter != null) {
            if (StringUtils.isNotBlank(filter.getActivityId())) {
                return true;
            }
            if (StringUtils.isNotBlank(filter.getProcessDefinitionKey())) {
                return true;
            }
            if (StringUtils.isNotBlank(filter.getIncidentMessageLike())) {
                return true;
            }
            if (filter.getIncidentTimestampBefore() != null || filter.getIncidentTimestampAfter() != null) {
                return true;
            }
        }
        if (sort == null || sort.getOrders().isEmpty()) {
            return false;
        }
        if (sort.getOrders().size() > 1) {
            return true;
        }
        String property = sort.getOrders().getFirst().getProperty();
        return isClientOnlySortProperty(property);
    }

    protected boolean isClientOnlySortProperty(String property) {
        return switch (property) {
            case "type", "message", "activityId", "failedActivityId", "processDefinitionKey" -> true;
            default -> false;
        };
    }

    protected FlowableQueries.FlowableListQuery buildListQuery(IncidentLoadContext loadContext) {
        int start = loadContext.getFirstResult() != null ? Math.max(0, loadContext.getFirstResult()) : 0;
        int size = loadContext.getMaxResults() != null && loadContext.getMaxResults() > 0
                ? loadContext.getMaxResults()
                : FlowableQueries.DEFAULT_PAGE_SIZE;
        return FlowableQueries.list(start, size, loadContext.getSort(), SORT_PROPERTIES);
    }

    protected List<FlowableJobResponse> loadAllDeadletterRows(FlowableManagementApiClient client,
                                                              @Nullable IncidentFilter filter,
                                                              @Nullable String tenantId) {
        List<FlowableJobResponse> rows = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableDataResponse<FlowableJobResponse> page = loadPage(client, filter, tenantId,
                    FlowableQueries.list(start, UNPAGED_PAGE_SIZE, null, SORT_PROPERTIES));
            List<FlowableJobResponse> data = page.getData() != null ? page.getData() : List.of();
            rows.addAll(data);
            if (data.isEmpty() || data.size() < UNPAGED_PAGE_SIZE || rows.size() >= page.getTotal()) {
                break;
            }
            start += UNPAGED_PAGE_SIZE;
        }
        return rows;
    }

    protected FlowableDataResponse<FlowableJobResponse> loadPage(FlowableManagementApiClient client,
                                                                 @Nullable IncidentFilter filter,
                                                                 @Nullable String tenantId,
                                                                 FlowableQueries.FlowableListQuery page) {
        ResponseEntity<FlowableDataResponse<FlowableJobResponse>> response = client.listDeadletterJobs(
                incidentId(filter),
                processInstanceId(filter),
                null,
                processDefinitionId(filter),
                null,
                null,
                null,
                null,
                null,
                null,
                tenantId,
                null,
                page.start(),
                page.size(),
                page.sort(),
                page.order());
        FlowableDataResponse<FlowableJobResponse> body = response != null ? response.getBody() : null;
        if (body == null) {
            FlowableDataResponse<FlowableJobResponse> empty = new FlowableDataResponse<>();
            empty.setData(List.of());
            empty.setTotal(0L);
            return empty;
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    protected boolean matchesClientFilters(IncidentData incident, @Nullable IncidentFilter filter) {
        if (filter == null) {
            return true;
        }
        if (StringUtils.isNotBlank(filter.getActivityId())) {
            if (!StringUtils.equals(filter.getActivityId(), incident.getActivityId())
                    && !StringUtils.equals(filter.getActivityId(), incident.getFailedActivityId())) {
                return false;
            }
        }
        if (StringUtils.isNotBlank(filter.getProcessDefinitionKey())) {
            String key = definitionKeyFromId(incident.getProcessDefinitionId());
            if (!StringUtils.equals(filter.getProcessDefinitionKey(), key)) {
                return false;
            }
        }
        if (StringUtils.isNotBlank(filter.getIncidentMessageLike())) {
            String message = incident.getMessage();
            if (message == null || !StringUtils.containsIgnoreCase(message, filter.getIncidentMessageLike())) {
                return false;
            }
        }
        if (filter.getIncidentTimestampBefore() != null) {
            OffsetDateTime timestamp = incident.getTimestamp();
            if (timestamp == null || !timestamp.isBefore(filter.getIncidentTimestampBefore())) {
                return false;
            }
        }
        if (filter.getIncidentTimestampAfter() != null) {
            OffsetDateTime timestamp = incident.getTimestamp();
            if (timestamp == null || !timestamp.isAfter(filter.getIncidentTimestampAfter())) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    protected String incidentId(@Nullable IncidentFilter filter) {
        return filter != null ? blankToNull(filter.getIncidentId()) : null;
    }

    @Nullable
    protected String processInstanceId(@Nullable IncidentFilter filter) {
        return filter != null ? blankToNull(filter.getProcessInstanceId()) : null;
    }

    @Nullable
    protected String processDefinitionId(@Nullable IncidentFilter filter) {
        return filter != null ? blankToNull(filter.getProcessDefinitionId()) : null;
    }

    protected List<IncidentData> applyClientSort(List<IncidentData> incidents, @Nullable Sort sort) {
        if (sort == null || sort.getOrders().isEmpty()) {
            return incidents;
        }
        List<IncidentData> copy = new ArrayList<>(incidents);
        Comparator<IncidentData> comparator = null;
        for (Sort.Order order : sort.getOrders()) {
            Comparator<IncidentData> next = comparatorForProperty(order.getProperty());
            if (next == null) {
                continue;
            }
            if (order.getDirection() == Sort.Direction.DESC) {
                next = next.reversed();
            }
            comparator = comparator == null ? next : comparator.thenComparing(next);
        }
        if (comparator != null) {
            copy.sort(comparator);
        }
        return copy;
    }

    @Nullable
    protected Comparator<IncidentData> comparatorForProperty(String property) {
        return switch (property) {
            case "id", "incidentId" -> Comparator.comparing(IncidentData::getId, Comparator.nullsLast(String::compareTo));
            case "type" -> Comparator.comparing(IncidentData::getType, Comparator.nullsLast(String::compareTo));
            case "message" -> Comparator.comparing(IncidentData::getMessage, Comparator.nullsLast(String::compareTo));
            case "activityId", "failedActivityId" ->
                    Comparator.comparing(IncidentData::getActivityId, Comparator.nullsLast(String::compareTo));
            case "timestamp", "createTime" ->
                    Comparator.comparing(IncidentData::getTimestamp, Comparator.nullsLast(Comparator.naturalOrder()));
            case "processInstanceId" ->
                    Comparator.comparing(IncidentData::getProcessInstanceId, Comparator.nullsLast(String::compareTo));
            case "processDefinitionId" ->
                    Comparator.comparing(IncidentData::getProcessDefinitionId, Comparator.nullsLast(String::compareTo));
            case "processDefinitionKey" -> Comparator.comparing(
                    incident -> definitionKeyFromId(incident.getProcessDefinitionId()),
                    Comparator.nullsLast(String::compareTo));
            default -> null;
        };
    }

    protected List<IncidentData> applyClientPaging(List<IncidentData> incidents, @Nullable Integer firstResult,
                                                 @Nullable Integer maxResults) {
        if (firstResult == null && maxResults == null) {
            return incidents;
        }
        int from = firstResult != null ? Math.max(0, firstResult) : 0;
        if (from >= incidents.size()) {
            return List.of();
        }
        if (maxResults == null) {
            return incidents.subList(from, incidents.size());
        }
        int to = Math.min(incidents.size(), from + Math.max(0, maxResults));
        return incidents.subList(from, to);
    }

    @Nullable
    protected String definitionKeyFromId(@Nullable String definitionId) {
        if (StringUtils.isBlank(definitionId)) {
            return null;
        }
        String[] parts = definitionId.split(":", -1);
        if (parts.length < 3) {
            return null;
        }
        int versionPartIndex = parts.length - 2;
        try {
            Integer.parseInt(parts[versionPartIndex]);
        } catch (NumberFormatException e) {
            return null;
        }
        String key = String.join(":", Arrays.copyOf(parts, versionPartIndex));
        return key.isEmpty() ? null : key;
    }

    protected <T> T handleLoadFailure(Exception e, String operation, T emptyValue) {
        Throwable rootCause = ExceptionUtils.getRootCause(e);
        if (rootCause instanceof EngineNotSelectedException) {
            log.warn("Unable to load {} because BPM engine not selected", operation);
            return emptyValue;
        }
        if (isConnectionError(rootCause)) {
            log.error("Unable to load {} because of connection error: {}", operation, e.getMessage());
            throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
        }
        throwUnchecked(e);
        return emptyValue;
    }

    protected void throwUnchecked(Exception e) {
        if (e instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        throw new RuntimeException(e);
    }

    protected boolean isNotFound(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof FeignException feignException && feignException.status() == 404) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    @Nullable
    protected String blankToNull(@Nullable String value) {
        return StringUtils.isBlank(value) ? null : value;
    }
}