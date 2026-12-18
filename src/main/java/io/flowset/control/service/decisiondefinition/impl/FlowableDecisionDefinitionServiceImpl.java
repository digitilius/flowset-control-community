/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.decisiondefinition.impl;

import feign.FeignException;
import feign.utils.ExceptionUtils;
import io.flowset.control.entity.decisiondefinition.DecisionDefinitionData;
import io.flowset.control.entity.filter.DecisionDefinitionFilter;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.mapper.FlowableDecisionDefinitionMapper;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableDecision;
import io.flowset.control.restsupport.flowable.FlowableDmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableFeignErrors;
import io.flowset.control.restsupport.flowable.FlowableQueries;
import io.flowset.control.service.decisiondefinition.DecisionDefinitionLoadContext;
import io.flowset.control.service.decisiondefinition.DecisionDefinitionService;
import io.flowset.control.service.engine.EngineServiceDelegate;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.jmix.core.Sort;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;

import static io.flowset.control.util.ExceptionUtils.isConnectionError;

/**
 * Flowable decision-definition adapter using the DMN REST API. Flowable has no {@code idIn} query parameter, so ID
 * lists are loaded with individual {@code GET /decisions/{id}} calls. {@code versionTag} is not supported and is
 * ignored with a warning.
 */
@EngineServiceDelegate
@Service("control_FlowableDecisionDefinitionService")
@Slf4j
public class FlowableDecisionDefinitionServiceImpl implements DecisionDefinitionService {

    protected static final int UNPAGED_PAGE_SIZE = 500;
    protected static final Map<String, String> SORT_PROPERTIES = Map.of(
            "name", "name",
            "key", "key",
            "version", "version");

    protected final FlowableDmnClientFactory dmnClientFactory;
    protected final EngineTenantProvider engineTenantProvider;
    protected final FlowableDecisionDefinitionMapper decisionDefinitionMapper;

    public FlowableDecisionDefinitionServiceImpl(FlowableDmnClientFactory dmnClientFactory,
                                                 EngineTenantProvider engineTenantProvider,
                                                 FlowableDecisionDefinitionMapper decisionDefinitionMapper) {
        this.dmnClientFactory = dmnClientFactory;
        this.engineTenantProvider = engineTenantProvider;
        this.decisionDefinitionMapper = decisionDefinitionMapper;
    }

    @Override
    public List<DecisionDefinitionData> findLatestVersions() {
        try {
            DecisionDefinitionFilter filter = new DecisionDefinitionFilter();
            filter.setLatestVersionOnly(true);
            return loadAllPages(createClient(), filter, Sort.by(Sort.Direction.ASC, "version"));
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load latest versions of decision definitions because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load latest versions of decision definitions because of connection error: {}",
                        e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public List<DecisionDefinitionData> findAllByKey(String decisionDefinitionKey) {
        try {
            DecisionDefinitionFilter filter = new DecisionDefinitionFilter();
            filter.setKey(decisionDefinitionKey);
            filter.setLatestVersionOnly(false);
            return loadAllPages(createClient(), filter, Sort.by(Sort.Direction.ASC, "version"));
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load decision definition versions by key because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load decision definition versions by key because of connection error: {}",
                        e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public List<DecisionDefinitionData> findAll(DecisionDefinitionLoadContext context) {
        try {
            DecisionDefinitionFilter filter = context.getFilter();
            warnIfVersionTagIgnored(filter);
            FlowableDmnApiClient client = createClient();

            if (hasIdInFilter(filter)) {
                List<FlowableDecision> decisions = loadEmulatedByIds(client, filter);
                decisions = sortDecisions(decisions, context.getSort());
                decisions = pageDecisions(decisions, context.getFirstResult(), context.getMaxResults());
                return map(decisions);
            }

            if (context.getFirstResult() != null && context.getMaxResults() != null) {
                FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                        context.getFirstResult(), context.getMaxResults(), context.getSort(), SORT_PROPERTIES);
                FlowableDataResponse<FlowableDecision> response = loadPage(
                        client, page, filter, engineTenantProvider.getCurrentUserTenantId());
                return map(response.getData());
            }
            return loadAllPages(client, filter, context.getSort());
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load decision definitions because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load decision definitions because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    @Override
    public long getCount(@Nullable DecisionDefinitionFilter filter) {
        try {
            warnIfVersionTagIgnored(filter);
            FlowableDmnApiClient client = createClient();
            if (hasIdInFilter(filter)) {
                return loadEmulatedByIds(client, filter).size();
            }

            FlowableDataResponse<FlowableDecision> response = loadPage(
                    client, FlowableQueries.list(0, 1), filter, engineTenantProvider.getCurrentUserTenantId());
            return response.getTotal();
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load count of decision definitions because BPM engine not selected");
                return 0;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load count of decision definitions because of connection error: {}",
                        e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public DecisionDefinitionData getById(String decisionDefinitionId) {
        try {
            FlowableDecision decision = getDecisionForCurrentTenant(createClient(), decisionDefinitionId);
            return decision != null ? decisionDefinitionMapper.toDecisionDefinitionData(decision) : null;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load decision definition by id '{}' because BPM engine not selected",
                        decisionDefinitionId);
                return null;
            }
            if (isNotFound(e)) {
                log.warn("Unable to load decision definition by id '{}' because decision does not exist",
                        decisionDefinitionId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable load decision definition by id '{}' because of connection error: {}",
                        decisionDefinitionId, e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    @Override
    public String getDmnXml(String decisionDefinitionId) {
        try {
            FlowableDmnApiClient client = createClient();
            if (getDecisionForCurrentTenant(client, decisionDefinitionId) == null) {
                return null;
            }
            ResponseEntity<byte[]> response = client.getDecisionResourceData(decisionDefinitionId);
            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                return null;
            }
            return new String(response.getBody(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load decision definition XML by id '{}' because BPM engine not selected",
                        decisionDefinitionId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable load decision definition XML by id '{}' because of connection error: {}",
                        decisionDefinitionId, e.getMessage());
                return null;
            }
            if (rootCause instanceof FeignException feignException && feignException.status() == 404) {
                log.warn("Unable to load decision definition XML by id '{}' because decision does not exist",
                        decisionDefinitionId);
                return null;
            }
            if (isNotFound(e)) {
                return null;
            }
            throw e;
        }
    }

    @Override
    public List<DecisionDefinitionData> findAllByIds(Collection<String> ids) {
        if (CollectionUtils.isEmpty(ids)) {
            return List.of();
        }
        try {
            DecisionDefinitionFilter filter = new DecisionDefinitionFilter();
            filter.setIdIn(ids.stream().filter(Objects::nonNull).distinct().toList());
            return map(loadEmulatedByIds(createClient(), filter));
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load decision definitions by ids because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable load decision definitions by ids because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    protected FlowableDmnApiClient createClient() {
        return dmnClientFactory.createClient();
    }

    protected List<DecisionDefinitionData> loadAllPages(FlowableDmnApiClient client,
                                                        @Nullable DecisionDefinitionFilter filter,
                                                        @Nullable Sort sort) {
        String tenantId = engineTenantProvider.getCurrentUserTenantId();
        return map(loadAllDecisionPages(client, filter, sort, tenantId));
    }

    protected List<FlowableDecision> loadAllDecisionPages(FlowableDmnApiClient client,
                                                          @Nullable DecisionDefinitionFilter filter,
                                                          @Nullable Sort sort,
                                                          @Nullable String tenantId) {
        List<FlowableDecision> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                    start, UNPAGED_PAGE_SIZE, sort, SORT_PROPERTIES);
            FlowableDataResponse<FlowableDecision> response = loadPage(client, page, filter, tenantId);
            List<FlowableDecision> data = response.getData();
            result.addAll(data);

            if (data.isEmpty() || result.size() >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected FlowableDataResponse<FlowableDecision> loadPage(
            FlowableDmnApiClient client,
            FlowableQueries.FlowableListQuery page,
            @Nullable DecisionDefinitionFilter filter,
            @Nullable String tenantId) {
        ResponseEntity<FlowableDataResponse<FlowableDecision>> response = client.listDecisions(
                textFilter(filter != null ? filter.getKey() : null),
                likeFilter(filter != null ? filter.getKeyLike() : null),
                null,
                likeFilter(filter != null ? filter.getNameLike() : null),
                null,
                null,
                null,
                null,
                filter != null ? filter.getVersion() : null,
                latestFilter(filter),
                textFilter(filter != null ? filter.getDeploymentId() : null),
                null,
                textFilter(tenantId),
                null,
                null,
                page.start(),
                page.size(),
                page.sort(),
                page.order());

        FlowableDataResponse<FlowableDecision> body = response.getBody();
        if (body == null) {
            body = new FlowableDataResponse<>();
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    protected List<FlowableDecision> loadEmulatedByIds(FlowableDmnApiClient client,
                                                     @Nullable DecisionDefinitionFilter filter) {
        if (filter == null || CollectionUtils.isEmpty(filter.getIdIn())) {
            return List.of();
        }
        String tenantId = engineTenantProvider.getCurrentUserTenantId();
        Map<String, FlowableDecision> result = new LinkedHashMap<>();
        for (String id : filter.getIdIn()) {
            if (id == null) {
                continue;
            }
            FlowableDecision decision = getDecisionForTenant(client, id, tenantId);
            if (decision != null && matchesFilters(decision, filter, tenantId)) {
                result.putIfAbsent(decision.getId(), decision);
            }
        }
        List<FlowableDecision> decisions = new ArrayList<>(result.values());
        if (filter != null && Boolean.TRUE.equals(filter.getLatestVersionOnly())) {
            decisions = retainLatestVersions(decisions);
        }
        return decisions;
    }

    @Nullable
    protected FlowableDecision getDecisionForCurrentTenant(FlowableDmnApiClient client, String decisionDefinitionId) {
        return getDecisionForTenant(client, decisionDefinitionId, engineTenantProvider.getCurrentUserTenantId());
    }

    @Nullable
    protected FlowableDecision getDecisionForTenant(FlowableDmnApiClient client,
                                                      String decisionDefinitionId,
                                                      @Nullable String tenantId) {
        try {
            ResponseEntity<FlowableDecision> response = client.getDecision(decisionDefinitionId);
            FlowableDecision decision = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || decision == null) {
                return null;
            }
            if (tenantId != null && !tenantId.equals(blankToNull(decision.getTenantId()))) {
                return null;
            }
            return decision;
        } catch (RuntimeException e) {
            if (isNotFound(e)) {
                return null;
            }
            throw e;
        }
    }

    protected boolean matchesFilters(FlowableDecision decision,
                                       @Nullable DecisionDefinitionFilter filter,
                                       @Nullable String tenantId) {
        if (tenantId != null && !tenantId.equals(blankToNull(decision.getTenantId()))) {
            return false;
        }
        if (filter == null) {
            return true;
        }
        if (StringUtils.isNotBlank(filter.getKey()) && !filter.getKey().equals(decision.getKey())) {
            return false;
        }
        if (StringUtils.isNotBlank(filter.getKeyLike()) && !matchesLike(decision.getKey(), filter.getKeyLike())) {
            return false;
        }
        if (StringUtils.isNotBlank(filter.getNameLike()) && !matchesLike(decision.getName(), filter.getNameLike())) {
            return false;
        }
        if (filter.getVersion() != null && !filter.getVersion().equals(decision.getVersion())) {
            return false;
        }
        if (StringUtils.isNotBlank(filter.getDeploymentId())
                && !filter.getDeploymentId().equals(decision.getDeploymentId())) {
            return false;
        }
        return true;
    }

    protected List<FlowableDecision> retainLatestVersions(List<FlowableDecision> decisions) {
        Map<String, FlowableDecision> latestByKey = new LinkedHashMap<>();
        for (FlowableDecision decision : decisions) {
            if (decision.getKey() == null) {
                continue;
            }
            FlowableDecision existing = latestByKey.get(decision.getKey());
            if (existing == null
                    || decision.getVersion() != null && existing.getVersion() != null
                    && decision.getVersion() > existing.getVersion()) {
                latestByKey.put(decision.getKey(), decision);
            }
        }
        return new ArrayList<>(latestByKey.values());
    }

    protected List<FlowableDecision> sortDecisions(List<FlowableDecision> decisions, @Nullable Sort sort) {
        FlowableQueries.FlowableListQuery query = FlowableQueries.list(0, 1, sort, SORT_PROPERTIES);
        if (query.sort() == null) {
            return decisions;
        }

        Comparator<FlowableDecision> comparator = switch (query.sort()) {
            case "name" -> decisionComparator(FlowableDecision::getName);
            case "key" -> decisionComparator(FlowableDecision::getKey);
            case "version" -> decisionComparator(FlowableDecision::getVersion);
            default -> null;
        };
        if (comparator == null) {
            return decisions;
        }
        if (FlowableQueries.ORDER_DESC.equals(query.order())) {
            comparator = comparator.reversed();
        }
        return decisions.stream().sorted(comparator).toList();
    }

    protected <T extends Comparable<? super T>> Comparator<FlowableDecision> decisionComparator(
            Function<FlowableDecision, T> propertyExtractor) {
        return Comparator.comparing(propertyExtractor, Comparator.nullsFirst(Comparator.naturalOrder()));
    }

    protected List<FlowableDecision> pageDecisions(List<FlowableDecision> decisions,
                                                   @Nullable Integer firstResult,
                                                   @Nullable Integer maxResults) {
        if (firstResult == null || maxResults == null) {
            return decisions;
        }
        FlowableQueries.list(firstResult, maxResults);

        int fromIndex = Math.min(firstResult, decisions.size());
        long requestedEnd = (long) firstResult + maxResults;
        int toIndex = (int) Math.min(requestedEnd, decisions.size());
        return decisions.subList(fromIndex, toIndex);
    }

    protected List<DecisionDefinitionData> map(@Nullable Collection<FlowableDecision> decisions) {
        if (decisions == null) {
            return List.of();
        }
        return decisions.stream()
                .map(decisionDefinitionMapper::toDecisionDefinitionData)
                .toList();
    }

    protected boolean hasIdInFilter(@Nullable DecisionDefinitionFilter filter) {
        return filter != null && CollectionUtils.isNotEmpty(filter.getIdIn());
    }

    protected void warnIfVersionTagIgnored(@Nullable DecisionDefinitionFilter filter) {
        if (filter != null && StringUtils.isNotBlank(filter.getVersionTag())) {
            log.warn("Flowable does not support decision definition version tags; ignoring versionTag '{}'",
                    filter.getVersionTag());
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

    @Nullable
    protected String likeFilter(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? "%" + value + "%" : null;
    }

    @Nullable
    protected Boolean latestFilter(@Nullable DecisionDefinitionFilter filter) {
        return filter != null && Boolean.TRUE.equals(filter.getLatestVersionOnly()) ? Boolean.TRUE : null;
    }

    protected boolean matchesLike(@Nullable String value, String filter) {
        if (value == null) {
            return false;
        }
        String pattern = "%" + filter + "%";
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < pattern.length(); i++) {
            char character = pattern.charAt(i);
            if (character == '%') {
                regex.append(".*");
            } else if (character == '_') {
                regex.append('.');
            } else {
                if ("\\.[]{}()*+-?^$|".indexOf(character) >= 0) {
                    regex.append('\\');
                }
                regex.append(character);
            }
        }
        return Pattern.compile(regex.toString(), Pattern.DOTALL).matcher(value).matches();
    }

    protected boolean isNotFound(Throwable error) {
        return FlowableFeignErrors.isNotFound(error);
    }
}