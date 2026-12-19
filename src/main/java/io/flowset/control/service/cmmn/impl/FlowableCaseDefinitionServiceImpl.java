/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.cmmn.impl;

import feign.FeignException;
import feign.utils.ExceptionUtils;
import io.flowset.control.entity.cmmn.CaseDefinitionData;
import io.flowset.control.entity.cmmn.CaseDefinitionFilter;
import io.flowset.control.entity.cmmn.CmmnDeploymentData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.mapper.FlowableCaseDefinitionMapper;
import io.flowset.control.restsupport.flowable.FlowableCaseDefinition;
import io.flowset.control.restsupport.flowable.FlowableCmmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableCmmnDeployment;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrors;
import io.flowset.control.restsupport.flowable.FlowableHistoricCaseInstance;
import io.flowset.control.restsupport.flowable.FlowableQueries;
import io.flowset.control.service.cmmn.CaseDefinitionLoadContext;
import io.flowset.control.service.cmmn.CaseDefinitionService;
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
 * Flowable case-definition adapter using the CMMN REST API. Flowable has no {@code idIn} query parameter, so ID lists
 * are loaded with individual {@code GET /case-definitions/{id}} calls.
 */
@EngineServiceDelegate
@Service("control_FlowableCaseDefinitionService")
@Slf4j
public class FlowableCaseDefinitionServiceImpl implements CaseDefinitionService {

    protected static final int UNPAGED_PAGE_SIZE = 500;
    protected static final Map<String, String> SORT_PROPERTIES = Map.of(
            "name", "name",
            "key", "key",
            "version", "version");

    protected final FlowableCmmnClientFactory cmmnClientFactory;
    protected final EngineTenantProvider engineTenantProvider;
    protected final FlowableCaseDefinitionMapper caseDefinitionMapper;

    public FlowableCaseDefinitionServiceImpl(FlowableCmmnClientFactory cmmnClientFactory,
                                             EngineTenantProvider engineTenantProvider,
                                             FlowableCaseDefinitionMapper caseDefinitionMapper) {
        this.cmmnClientFactory = cmmnClientFactory;
        this.engineTenantProvider = engineTenantProvider;
        this.caseDefinitionMapper = caseDefinitionMapper;
    }

    @Override
    public List<CaseDefinitionData> findLatestVersions() {
        try {
            CaseDefinitionFilter filter = new CaseDefinitionFilter();
            filter.setLatestVersionOnly(true);
            return loadAllPages(createClient(), filter, Sort.by(Sort.Direction.ASC, "version"));
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load latest versions of case definitions because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load latest versions of case definitions because of connection error: {}",
                        e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public List<CaseDefinitionData> findAllByKey(String caseDefinitionKey) {
        try {
            CaseDefinitionFilter filter = new CaseDefinitionFilter();
            filter.setKey(caseDefinitionKey);
            filter.setLatestVersionOnly(false);
            return loadAllPages(createClient(), filter, Sort.by(Sort.Direction.ASC, "version"));
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load case definition versions by key because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load case definition versions by key because of connection error: {}",
                        e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public List<CaseDefinitionData> findAll(CaseDefinitionLoadContext context) {
        try {
            CaseDefinitionFilter filter = context.getFilter();
            FlowableCmmnApiClient client = createClient();

            if (hasIdInFilter(filter)) {
                List<FlowableCaseDefinition> definitions = loadEmulatedByIds(client, filter);
                definitions = sortDefinitions(definitions, context.getSort());
                definitions = pageDefinitions(definitions, context.getFirstResult(), context.getMaxResults());
                return map(definitions);
            }

            if (context.getFirstResult() != null && context.getMaxResults() != null) {
                FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                        context.getFirstResult(), context.getMaxResults(), context.getSort(), SORT_PROPERTIES);
                FlowableDataResponse<FlowableCaseDefinition> response = loadPage(
                        client, page, filter, engineTenantProvider.getCurrentUserTenantId());
                return map(response.getData());
            }
            return loadAllPages(client, filter, context.getSort());
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load case definitions because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load case definitions because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    @Override
    public long getCount(@Nullable CaseDefinitionFilter filter) {
        try {
            FlowableCmmnApiClient client = createClient();
            if (hasIdInFilter(filter)) {
                return loadEmulatedByIds(client, filter).size();
            }

            FlowableDataResponse<FlowableCaseDefinition> response = loadPage(
                    client, FlowableQueries.list(0, 1), filter, engineTenantProvider.getCurrentUserTenantId());
            return response.getTotal();
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load count of case definitions because BPM engine not selected");
                return 0;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load count of case definitions because of connection error: {}",
                        e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public CaseDefinitionData getById(String caseDefinitionId) {
        try {
            FlowableCaseDefinition definition = getDefinitionForCurrentTenant(createClient(), caseDefinitionId);
            return definition != null ? caseDefinitionMapper.toCaseDefinitionData(definition) : null;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load case definition by id '{}' because BPM engine not selected",
                        caseDefinitionId);
                return null;
            }
            if (isNotFound(e)) {
                log.warn("Unable to load case definition by id '{}' because case definition does not exist",
                        caseDefinitionId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable load case definition by id '{}' because of connection error: {}",
                        caseDefinitionId, e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    @Override
    public String getCmmnXml(String caseDefinitionId) {
        try {
            FlowableCmmnApiClient client = createClient();
            if (getDefinitionForCurrentTenant(client, caseDefinitionId) == null) {
                return null;
            }
            ResponseEntity<byte[]> response = client.getCaseDefinitionResourceData(caseDefinitionId);
            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                return null;
            }
            return new String(response.getBody(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load case definition XML by id '{}' because BPM engine not selected",
                        caseDefinitionId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable load case definition XML by id '{}' because of connection error: {}",
                        caseDefinitionId, e.getMessage());
                return null;
            }
            if (rootCause instanceof FeignException feignException && feignException.status() == 404) {
                log.warn("Unable to load case definition XML by id '{}' because case definition does not exist",
                        caseDefinitionId);
                return null;
            }
            if (isNotFound(e)) {
                return null;
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public byte[] getDiagramImage(String caseDefinitionId) {
        try {
            FlowableCmmnApiClient client = createClient();
            if (getDefinitionForCurrentTenant(client, caseDefinitionId) == null) {
                return null;
            }
            ResponseEntity<byte[]> response = client.getCaseDefinitionImage(caseDefinitionId);
            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                return null;
            }
            return response.getBody();
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load case definition diagram by id '{}' because BPM engine not selected",
                        caseDefinitionId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable load case definition diagram by id '{}' because of connection error: {}",
                        caseDefinitionId, e.getMessage());
                return null;
            }
            if (rootCause instanceof FeignException feignException && feignException.status() == 404) {
                log.debug("No diagram image for case definition id '{}'", caseDefinitionId);
                return null;
            }
            if (isNotFound(e)) {
                return null;
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public CmmnDeploymentData getCmmnDeployment(String cmmnDeploymentId) {
        try {
            ResponseEntity<FlowableCmmnDeployment> response = createClient().getDeployment(cmmnDeploymentId);
            FlowableCmmnDeployment body = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || body == null) {
                return null;
            }
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            if (tenantId != null && !tenantId.equals(blankToNull(body.getTenantId()))) {
                return null;
            }
            return caseDefinitionMapper.toCmmnDeploymentData(body);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load CMMN deployment by id '{}' because BPM engine not selected",
                        cmmnDeploymentId);
                return null;
            }
            if (isNotFound(e)) {
                log.warn("Unable to load CMMN deployment by id '{}' because deployment does not exist",
                        cmmnDeploymentId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable load CMMN deployment by id '{}' because of connection error: {}",
                        cmmnDeploymentId, e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    @Override
    public long getCaseInstanceCount(String caseDefinitionId) {
        try {
            FlowableCmmnApiClient client = createClient();
            if (getDefinitionForCurrentTenant(client, caseDefinitionId) == null) {
                return 0;
            }
            ResponseEntity<FlowableDataResponse<FlowableHistoricCaseInstance>> response =
                    client.listHistoricCaseInstances(
                            null,
                            caseDefinitionId,
                            null,
                            null,
                            null,
                            null,
                            textFilter(engineTenantProvider.getCurrentUserTenantId()),
                            null,
                            0,
                            1,
                            null,
                            null);
            FlowableDataResponse<FlowableHistoricCaseInstance> body = response.getBody();
            return body != null ? body.getTotal() : 0;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load case instance count for definition '{}' because BPM engine not selected",
                        caseDefinitionId);
                return 0;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load case instance count for definition '{}' because of connection error: {}",
                        caseDefinitionId, e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    @Override
    public List<CaseDefinitionData> findAllByIds(Collection<String> ids) {
        if (CollectionUtils.isEmpty(ids)) {
            return List.of();
        }
        try {
            CaseDefinitionFilter filter = new CaseDefinitionFilter();
            filter.setIdIn(ids.stream().filter(Objects::nonNull).distinct().toList());
            return map(loadEmulatedByIds(createClient(), filter));
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load case definitions by ids because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable load case definitions by ids because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    protected FlowableCmmnApiClient createClient() {
        return cmmnClientFactory.createClient();
    }

    protected List<CaseDefinitionData> loadAllPages(FlowableCmmnApiClient client,
                                                     @Nullable CaseDefinitionFilter filter,
                                                     @Nullable Sort sort) {
        String tenantId = engineTenantProvider.getCurrentUserTenantId();
        return map(loadAllDefinitionPages(client, filter, sort, tenantId));
    }

    protected List<FlowableCaseDefinition> loadAllDefinitionPages(FlowableCmmnApiClient client,
                                                                    @Nullable CaseDefinitionFilter filter,
                                                                    @Nullable Sort sort,
                                                                    @Nullable String tenantId) {
        List<FlowableCaseDefinition> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                    start, UNPAGED_PAGE_SIZE, sort, SORT_PROPERTIES);
            FlowableDataResponse<FlowableCaseDefinition> response = loadPage(client, page, filter, tenantId);
            List<FlowableCaseDefinition> data = response.getData();
            result.addAll(data);

            if (data.isEmpty() || result.size() >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected FlowableDataResponse<FlowableCaseDefinition> loadPage(
            FlowableCmmnApiClient client,
            FlowableQueries.FlowableListQuery page,
            @Nullable CaseDefinitionFilter filter,
            @Nullable String tenantId) {
        ResponseEntity<FlowableDataResponse<FlowableCaseDefinition>> response = client.listCaseDefinitions(
                textFilter(filter != null ? filter.getKey() : null),
                likeFilter(filter != null ? filter.getKeyLike() : null),
                null,
                likeFilter(filter != null ? filter.getNameLike() : null),
                null,
                null,
                filter != null ? filter.getVersion() : null,
                latestFilter(filter),
                textFilter(filter != null ? filter.getDeploymentId() : null),
                textFilter(tenantId),
                null,
                page.start(),
                page.size(),
                page.sort(),
                page.order());

        FlowableDataResponse<FlowableCaseDefinition> body = response.getBody();
        if (body == null) {
            body = new FlowableDataResponse<>();
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    protected List<FlowableCaseDefinition> loadEmulatedByIds(FlowableCmmnApiClient client,
                                                              @Nullable CaseDefinitionFilter filter) {
        if (filter == null || CollectionUtils.isEmpty(filter.getIdIn())) {
            return List.of();
        }
        String tenantId = engineTenantProvider.getCurrentUserTenantId();
        Map<String, FlowableCaseDefinition> result = new LinkedHashMap<>();
        for (String id : filter.getIdIn()) {
            if (id == null) {
                continue;
            }
            FlowableCaseDefinition definition = getDefinitionForTenant(client, id, tenantId);
            if (definition != null && matchesFilters(definition, filter, tenantId)) {
                result.putIfAbsent(definition.getId(), definition);
            }
        }
        List<FlowableCaseDefinition> definitions = new ArrayList<>(result.values());
        if (filter != null && Boolean.TRUE.equals(filter.getLatestVersionOnly())) {
            definitions = retainLatestVersions(definitions);
        }
        return definitions;
    }

    @Nullable
    protected FlowableCaseDefinition getDefinitionForCurrentTenant(FlowableCmmnApiClient client,
                                                                      String caseDefinitionId) {
        return getDefinitionForTenant(client, caseDefinitionId, engineTenantProvider.getCurrentUserTenantId());
    }

    @Nullable
    protected FlowableCaseDefinition getDefinitionForTenant(FlowableCmmnApiClient client,
                                                              String caseDefinitionId,
                                                              @Nullable String tenantId) {
        try {
            ResponseEntity<FlowableCaseDefinition> response = client.getCaseDefinition(caseDefinitionId);
            FlowableCaseDefinition definition = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || definition == null) {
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

    protected boolean matchesFilters(FlowableCaseDefinition definition,
                                       @Nullable CaseDefinitionFilter filter,
                                       @Nullable String tenantId) {
        if (tenantId != null && !tenantId.equals(blankToNull(definition.getTenantId()))) {
            return false;
        }
        if (filter == null) {
            return true;
        }
        if (StringUtils.isNotBlank(filter.getKey()) && !filter.getKey().equals(definition.getKey())) {
            return false;
        }
        if (StringUtils.isNotBlank(filter.getKeyLike()) && !matchesLike(definition.getKey(), filter.getKeyLike())) {
            return false;
        }
        if (StringUtils.isNotBlank(filter.getNameLike()) && !matchesLike(definition.getName(), filter.getNameLike())) {
            return false;
        }
        if (filter.getVersion() != null && !filter.getVersion().equals(definition.getVersion())) {
            return false;
        }
        if (StringUtils.isNotBlank(filter.getDeploymentId())
                && !filter.getDeploymentId().equals(definition.getDeploymentId())) {
            return false;
        }
        return true;
    }

    protected List<FlowableCaseDefinition> retainLatestVersions(List<FlowableCaseDefinition> definitions) {
        Map<String, FlowableCaseDefinition> latestByKey = new LinkedHashMap<>();
        for (FlowableCaseDefinition definition : definitions) {
            if (definition.getKey() == null) {
                continue;
            }
            FlowableCaseDefinition existing = latestByKey.get(definition.getKey());
            if (existing == null
                    || definition.getVersion() != null && existing.getVersion() != null
                    && definition.getVersion() > existing.getVersion()) {
                latestByKey.put(definition.getKey(), definition);
            }
        }
        return new ArrayList<>(latestByKey.values());
    }

    protected List<FlowableCaseDefinition> sortDefinitions(List<FlowableCaseDefinition> definitions,
                                                            @Nullable Sort sort) {
        FlowableQueries.FlowableListQuery query = FlowableQueries.list(0, 1, sort, SORT_PROPERTIES);
        if (query.sort() == null) {
            return definitions;
        }

        Comparator<FlowableCaseDefinition> comparator = switch (query.sort()) {
            case "name" -> definitionComparator(FlowableCaseDefinition::getName);
            case "key" -> definitionComparator(FlowableCaseDefinition::getKey);
            case "version" -> definitionComparator(FlowableCaseDefinition::getVersion);
            default -> null;
        };
        if (comparator == null) {
            return definitions;
        }
        if (FlowableQueries.ORDER_DESC.equals(query.order())) {
            comparator = comparator.reversed();
        }
        return definitions.stream().sorted(comparator).toList();
    }

    protected <T extends Comparable<? super T>> Comparator<FlowableCaseDefinition> definitionComparator(
            Function<FlowableCaseDefinition, T> propertyExtractor) {
        return Comparator.comparing(propertyExtractor, Comparator.nullsFirst(Comparator.naturalOrder()));
    }

    protected List<FlowableCaseDefinition> pageDefinitions(List<FlowableCaseDefinition> definitions,
                                                            @Nullable Integer firstResult,
                                                            @Nullable Integer maxResults) {
        if (firstResult == null || maxResults == null) {
            return definitions;
        }
        FlowableQueries.list(firstResult, maxResults);

        int fromIndex = Math.min(firstResult, definitions.size());
        long requestedEnd = (long) firstResult + maxResults;
        int toIndex = (int) Math.min(requestedEnd, definitions.size());
        return definitions.subList(fromIndex, toIndex);
    }

    protected List<CaseDefinitionData> map(@Nullable Collection<FlowableCaseDefinition> definitions) {
        if (definitions == null) {
            return List.of();
        }
        return definitions.stream()
                .map(caseDefinitionMapper::toCaseDefinitionData)
                .toList();
    }

    protected boolean hasIdInFilter(@Nullable CaseDefinitionFilter filter) {
        return filter != null && CollectionUtils.isNotEmpty(filter.getIdIn());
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
    protected Boolean latestFilter(@Nullable CaseDefinitionFilter filter) {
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