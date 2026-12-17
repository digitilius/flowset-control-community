/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.processdefinition.impl;

import feign.FeignException;
import feign.utils.ExceptionUtils;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.ProcessDefinitionFilter;
import io.flowset.control.entity.processdefinition.ProcessDefinitionData;
import io.flowset.control.entity.processdefinition.ProcessDefinitionState;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableProcessDefinitionMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessDefinition;
import io.flowset.control.restsupport.flowable.FlowableProcessDefinitionActionRequest;
import io.flowset.control.restsupport.flowable.FlowableQueries;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineServiceDelegate;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.processdefinition.ProcessDefinitionLoadContext;
import io.flowset.control.service.processdefinition.ProcessDefinitionService;
import io.jmix.core.Sort;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

import static io.flowset.control.util.ExceptionUtils.isConnectionError;

/**
 * Flowable process-definition adapter. Flowable has no ID-list, key-list, or version-tag query parameters, so ID/key
 * lists are emulated and a requested version tag is ignored with a warning. Flowable has no suspend/activate-by-key
 * endpoint and no process-definition delete endpoint, so those operations enumerate versions and delete the owning
 * deployments.
 */
@EngineServiceDelegate
@Service("control_FlowableProcessDefinitionService")
@Slf4j
public class FlowableProcessDefinitionServiceImpl implements ProcessDefinitionService {

    protected static final int UNPAGED_PAGE_SIZE = 500;
    protected static final String ACTION_ACTIVATE = "activate";
    protected static final String ACTION_SUSPEND = "suspend";
    protected static final Map<String, String> SORT_PROPERTIES = Map.of(
            "name", "name",
            "key", "key",
            "version", "version");

    protected final EngineService engineService;
    protected final FeignClientProvider feignClientProvider;
    protected final EngineAuthenticator engineAuthenticator;
    protected final FlowableFeignErrorDecoder errorDecoder;
    protected final EngineTenantProvider engineTenantProvider;
    protected final FlowableProcessDefinitionMapper processDefinitionMapper;

    public FlowableProcessDefinitionServiceImpl(EngineService engineService,
                                                FeignClientProvider feignClientProvider,
                                                EngineAuthenticator engineAuthenticator,
                                                FlowableFeignErrorDecoder errorDecoder,
                                                EngineTenantProvider engineTenantProvider,
                                                FlowableProcessDefinitionMapper processDefinitionMapper) {
        this.engineService = engineService;
        this.feignClientProvider = feignClientProvider;
        this.engineAuthenticator = engineAuthenticator;
        this.errorDecoder = errorDecoder;
        this.engineTenantProvider = engineTenantProvider;
        this.processDefinitionMapper = processDefinitionMapper;
    }

    @Override
    public List<ProcessDefinitionData> findLatestVersions() {
        try {
            ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
            filter.setLatestVersionOnly(true);
            return loadAllPages(createClient(), filter, Sort.by(Sort.Direction.ASC, "version"));
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load latest versions of process definitions because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load latest versions of process definitions because of connection error: {}",
                        e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public List<ProcessDefinitionData> findAllByKey(String processDefinitionKey) {
        try {
            ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
            filter.setKey(processDefinitionKey);
            filter.setLatestVersionOnly(false);
            return loadAllPages(createClient(), filter, Sort.by(Sort.Direction.ASC, "version"));
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load process definition versions by key because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load process definition versions by key because of connection error: {}",
                        e.getMessage());
                return List.of();
            }
            throw e;
        }
    }

    @Override
    public List<ProcessDefinitionData> findAll(ProcessDefinitionLoadContext context) {
        try {
            ProcessDefinitionFilter filter = context.getFilter();
            warnIfVersionTagIgnored(filter);
            FlowableProcessApiClient client = createClient();

            if (hasListEmulationFilter(filter)) {
                List<FlowableProcessDefinition> definitions = loadEmulatedDefinitions(client, filter);
                definitions = sortDefinitions(definitions, context.getSort());
                definitions = pageDefinitions(definitions, context.getFirstResult(), context.getMaxResults());
                return map(definitions);
            }

            if (context.getFirstResult() != null && context.getMaxResults() != null) {
                FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                        context.getFirstResult(), context.getMaxResults(), context.getSort(), SORT_PROPERTIES);
                FlowableDataResponse<FlowableProcessDefinition> response = loadPage(
                        client, page, filter, engineTenantProvider.getCurrentUserTenantId());
                return map(response.getData());
            }
            return loadAllPages(client, filter, context.getSort());
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load process definitions because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load process definitions because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    @Override
    public long getCount(@Nullable ProcessDefinitionFilter filter) {
        try {
            warnIfVersionTagIgnored(filter);
            FlowableProcessApiClient client = createClient();
            if (hasListEmulationFilter(filter)) {
                return loadEmulatedDefinitions(client, filter).size();
            }

            FlowableDataResponse<FlowableProcessDefinition> response = loadPage(
                    client, FlowableQueries.list(0, 1), filter, engineTenantProvider.getCurrentUserTenantId());
            return response.getTotal();
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load get count of process definitions because BPM engine not selected");
                return 0;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load get count of process definitions because of connection error: {}",
                        e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public ProcessDefinitionData getById(String processDefinitionId) {
        try {
            FlowableProcessDefinition definition = getDefinitionForCurrentTenant(createClient(), processDefinitionId);
            return definition != null ? processDefinitionMapper.toProcessDefinitionData(definition) : null;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load process definition by id '{}' because BPM engine not selected",
                        processDefinitionId);
                return null;
            }
            if (isNotFound(e)) {
                log.warn("Unable to load process definition by id '{}' because process does not exist",
                        processDefinitionId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable load process definition by id '{}' because of connection error: {}",
                        processDefinitionId, e.getMessage());
                throw new EngineConnectionFailedException(rootCause.getMessage(), -1, rootCause.getMessage());
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public String getBpmnXml(String processDefinitionId) {
        try {
            FlowableProcessApiClient client = createClient();
            if (getDefinitionForCurrentTenant(client, processDefinitionId) == null) {
                return null;
            }

            ResponseEntity<String> response = client.getProcessDefinitionResourceData(processDefinitionId);
            return response.getStatusCode().is2xxSuccessful() ? response.getBody() : null;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load process definition XML by id '{}' because BPM engine not selected",
                        processDefinitionId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable load process definition XML by id '{}' because of connection error: {}",
                        processDefinitionId, e.getMessage());
                return null;
            }
            if (isNotFound(e)) {
                log.warn("Unable to load process definition XML by id '{}' because process does not exist",
                        processDefinitionId);
                return null;
            }
            throw e;
        }
    }

    @Override
    public void activateById(String processDefinitionId, boolean activateBelongsInstances) {
        try {
            changeSuspensionStateById(createClient(), processDefinitionId, activateBelongsInstances, ACTION_ACTIVATE);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (isConnectionError(rootCause)) {
                log.error("Unable to activate process definition by id '{}' because of connection error: {}",
                        processDefinitionId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public void activateAllVersionsByKey(String processDefinitionKey, boolean activateBelongsInstances) {
        try {
            changeSuspensionStateByKey(createClient(), processDefinitionKey, activateBelongsInstances, ACTION_ACTIVATE);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (isConnectionError(rootCause)) {
                log.error("Unable to activate process definitions by key '{}' because of connection error: {}",
                        processDefinitionKey, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public void suspendById(String processDefinitionId, boolean suspendBelongsInstances) {
        try {
            changeSuspensionStateById(createClient(), processDefinitionId, suspendBelongsInstances, ACTION_SUSPEND);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (isConnectionError(rootCause)) {
                log.error("Unable to suspend process definition by id '{}' because of connection error: {}",
                        processDefinitionId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public void suspendAllVersionsByKey(String processDefinitionKey, boolean suspendBelongsInstances) {
        try {
            changeSuspensionStateByKey(createClient(), processDefinitionKey, suspendBelongsInstances, ACTION_SUSPEND);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (isConnectionError(rootCause)) {
                log.error("Unable to suspend process definitions by key '{}' because of connection error: {}",
                        processDefinitionKey, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public void deleteAllVersionsByKey(String processDefinitionKey, boolean deleteAllRelatedInstances) {
        try {
            FlowableProcessApiClient client = createClient();
            Set<String> deploymentIds = new LinkedHashSet<>();
            for (FlowableProcessDefinition definition : loadVersionsForCurrentTenant(client, processDefinitionKey)) {
                if (definition != null && definition.getDeploymentId() != null) {
                    deploymentIds.add(definition.getDeploymentId());
                }
            }
            deleteDeploymentIds(client, deploymentIds, deleteAllRelatedInstances);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (isConnectionError(rootCause)) {
                log.error("Unable to delete process definitions by key '{}' because of connection error: {}",
                        processDefinitionKey, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public void deleteById(String processDefinitionId, boolean deleteAllRelatedInstances) {
        try {
            FlowableProcessApiClient client = createClient();
            FlowableProcessDefinition definition = getDefinitionForDelete(client, processDefinitionId);
            String deploymentId = definition.getDeploymentId();
            if (StringUtils.isBlank(deploymentId)) {
                throw new IllegalStateException(
                        "Process definition '" + processDefinitionId + "' has no deployment id");
            }
            log.warn("Deleting deployment '{}' for process definition '{}' with cascade={}; this removes all "
                    + "resources and process definitions in the deployment",
                    deploymentId, processDefinitionId, deleteAllRelatedInstances);
            client.deleteDeployment(deploymentId, deleteAllRelatedInstances);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (isConnectionError(rootCause)) {
                log.error("Unable to delete process definition by id '{}' because of connection error: {}",
                        processDefinitionId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), -1, e.getMessage());
            }
            throw e;
        }
    }

    protected void changeSuspensionStateById(FlowableProcessApiClient client,
                                             String processDefinitionId,
                                             boolean includeInstances,
                                             String action) {
        FlowableProcessDefinitionActionRequest request = new FlowableProcessDefinitionActionRequest();
        request.setAction(action);
        request.setIncludeProcessInstances(includeInstances);
        try {
            client.updateProcessDefinition(processDefinitionId, request);
        } catch (RuntimeException e) {
            if (isTargetStateConflict(e, action)) {
                log.debug("Process definition '{}' is already in target state for action '{}'",
                        processDefinitionId, action);
                return;
            }
            throw e;
        }
    }

    protected void changeSuspensionStateByKey(FlowableProcessApiClient client,
                                              String processDefinitionKey,
                                              boolean includeInstances,
                                              String action) {
        List<FlowableProcessDefinition> definitions = loadVersionsForCurrentTenant(client, processDefinitionKey);
        for (FlowableProcessDefinition definition : definitions) {
            if (definition == null || StringUtils.isBlank(definition.getId())) {
                continue;
            }
            if (isAlreadyTargetState(definition, action)) {
                continue;
            }
            changeSuspensionStateById(client, definition.getId(), includeInstances, action);
        }
    }

    protected List<FlowableProcessDefinition> loadVersionsForCurrentTenant(FlowableProcessApiClient client,
                                                                           String processDefinitionKey) {
        String tenantId = blankToNull(engineTenantProvider.getCurrentUserTenantId());
        ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
        filter.setKey(processDefinitionKey);
        filter.setLatestVersionOnly(false);
        List<FlowableProcessDefinition> definitions = loadAllDefinitionPages(client, filter, null, tenantId);
        if (tenantId == null) {
            return definitions;
        }
        return definitions.stream()
                .filter(definition -> definition != null && tenantId.equals(definition.getTenantId()))
                .toList();
    }

    protected void deleteDeploymentIds(FlowableProcessApiClient client,
                                       Collection<String> deploymentIds,
                                       boolean cascade) {
        if (deploymentIds == null) {
            return;
        }
        for (String deploymentId : deploymentIds) {
            if (deploymentId == null) {
                continue;
            }
            log.warn("Deleting deployment '{}' with cascade={}; this removes all resources and process definitions "
                    + "in the deployment", deploymentId, cascade);
            try {
                client.deleteDeployment(deploymentId, cascade);
            } catch (RuntimeException e) {
                if (isNotFound(e)) {
                    log.warn("Deployment '{}' was not found while deleting process definitions; treating it as already "
                            + "deleted", deploymentId);
                    continue;
                }
                throw e;
            }
        }
    }

    protected boolean isTargetStateConflict(Throwable error, String action) {
        String expectedText = targetStateConflictText(action);
        if (expectedText == null) {
            return false;
        }
        Throwable current = error;
        while (current != null) {
            if (current instanceof RemoteProcessEngineException remoteException
                    && StringUtils.equalsIgnoreCase(remoteException.getEngineExceptionType(), "Conflict")
                    && StringUtils.containsIgnoreCase(remoteException.getResponseMessage(), expectedText)) {
                return true;
            }
            if (current instanceof FeignException feignException && feignException.status() == 409) {
                String body = feignException.contentUTF8();
                if (StringUtils.containsIgnoreCase(body, expectedText)) {
                    return true;
                }
            }
            Throwable cause = current.getCause();
            if (cause == current) {
                break;
            }
            current = cause;
        }
        return false;
    }

    @Nullable
    protected String targetStateConflictText(String action) {
        if (ACTION_ACTIVATE.equals(action)) {
            return "is already active";
        }
        if (ACTION_SUSPEND.equals(action)) {
            return "is already suspended";
        }
        return null;
    }

    protected boolean isAlreadyTargetState(FlowableProcessDefinition definition, String action) {
        boolean suspended = Boolean.TRUE.equals(definition.getSuspended());
        if (ACTION_SUSPEND.equals(action)) {
            return suspended;
        }
        if (ACTION_ACTIVATE.equals(action)) {
            return !suspended;
        }
        return false;
    }

    protected FlowableProcessDefinition getDefinitionForDelete(FlowableProcessApiClient client,
                                                               String processDefinitionId) {
        ResponseEntity<FlowableProcessDefinition> response = client.getProcessDefinition(processDefinitionId);
        FlowableProcessDefinition definition = response != null ? response.getBody() : null;
        if (response == null || !response.getStatusCode().is2xxSuccessful() || definition == null) {
            throw notFoundException(processDefinitionId);
        }
        String tenantId = blankToNull(engineTenantProvider.getCurrentUserTenantId());
        if (tenantId != null && !tenantId.equals(definition.getTenantId())) {
            throw notFoundException(processDefinitionId);
        }
        return definition;
    }

    protected RemoteProcessEngineException notFoundException(String processDefinitionId) {
        return new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a process definition with id '" + processDefinitionId + "'.");
    }

    @Nullable
    protected String blankToNull(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? value : null;
    }

    protected FlowableProcessApiClient createClient() {
        BpmEngine engine = engineService.getSelectedEngine();
        if (engine == null) {
            throw new EngineNotSelectedException("BPM engine not selected");
        }

        FeignClientCreationContext<FlowableProcessApiClient> context =
                new FeignClientCreationContext<>(FlowableProcessApiClient.class)
                        .setUrl(engine.getBaseUrl())
                        .setErrorDecoder(errorDecoder)
                        .setRequestInterceptor(engineAuthenticator.createLockAwareAuthInterceptor(engine));
        return feignClientProvider.createClient(context);
    }

    protected List<ProcessDefinitionData> loadAllPages(FlowableProcessApiClient client,
                                                       @Nullable ProcessDefinitionFilter filter,
                                                       @Nullable Sort sort) {
        String tenantId = engineTenantProvider.getCurrentUserTenantId();
        return map(loadAllDefinitionPages(client, filter, sort, tenantId));
    }

    protected List<FlowableProcessDefinition> loadAllDefinitionPages(FlowableProcessApiClient client,
                                                                     @Nullable ProcessDefinitionFilter filter,
                                                                     @Nullable Sort sort,
                                                                     @Nullable String tenantId) {
        List<FlowableProcessDefinition> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                    start, UNPAGED_PAGE_SIZE, sort, SORT_PROPERTIES);
            FlowableDataResponse<FlowableProcessDefinition> response = loadPage(client, page, filter, tenantId);
            List<FlowableProcessDefinition> data = response.getData();
            result.addAll(data);

            if (data.isEmpty() || result.size() >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected FlowableDataResponse<FlowableProcessDefinition> loadPage(
            FlowableProcessApiClient client,
            FlowableQueries.FlowableListQuery page,
            @Nullable ProcessDefinitionFilter filter,
            @Nullable String tenantId) {
        ResponseEntity<FlowableDataResponse<FlowableProcessDefinition>> response = client.listProcessDefinitions(
                page.start(),
                page.size(),
                page.sort(),
                page.order(),
                textFilter(filter != null ? filter.getKey() : null),
                likeFilter(filter != null ? filter.getKeyLike() : null),
                likeFilter(filter != null ? filter.getNameLike() : null),
                filter != null ? filter.getVersion() : null,
                textFilter(filter != null ? filter.getDeploymentId() : null),
                suspendedFilter(filter),
                latestFilter(filter),
                tenantId);

        FlowableDataResponse<FlowableProcessDefinition> body = response.getBody();
        if (body == null) {
            body = new FlowableDataResponse<>();
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    @Nullable
    protected FlowableProcessDefinition getDefinitionForCurrentTenant(FlowableProcessApiClient client,
                                                                      String processDefinitionId) {
        return getDefinitionForTenant(client, processDefinitionId, engineTenantProvider.getCurrentUserTenantId());
    }

    @Nullable
    protected FlowableProcessDefinition getDefinitionForTenant(FlowableProcessApiClient client,
                                                               String processDefinitionId,
                                                               @Nullable String tenantId) {
        try {
            ResponseEntity<FlowableProcessDefinition> response = client.getProcessDefinition(processDefinitionId);
            FlowableProcessDefinition definition = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || definition == null) {
                return null;
            }
            if (tenantId != null && !tenantId.equals(definition.getTenantId())) {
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

    protected List<FlowableProcessDefinition> loadEmulatedDefinitions(
            FlowableProcessApiClient client,
            ProcessDefinitionFilter filter) {
        String tenantId = engineTenantProvider.getCurrentUserTenantId();
        boolean hasIdFilter = CollectionUtils.isNotEmpty(filter.getIdIn());
        boolean hasKeyFilter = CollectionUtils.isNotEmpty(filter.getKeyIn());

        if (!hasIdFilter) {
            return loadDefinitionsByKeys(client, filter, filter.getKeyIn(), tenantId).values().stream()
                    .filter(definition -> matchesNonLatestFilters(definition, filter, tenantId))
                    .toList();
        }

        Map<String, FlowableProcessDefinition> definitionsById = loadDefinitionsByIds(client, filter, tenantId);
        List<FlowableProcessDefinition> result = definitionsById.values().stream()
                .filter(definition -> matchesNonLatestFilters(definition, filter, tenantId))
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        if (result.isEmpty()) {
            return result;
        }

        Collection<String> keysToQuery = null;
        if (hasKeyFilter) {
            keysToQuery = filter.getKeyIn();
        } else if (Boolean.TRUE.equals(filter.getLatestVersionOnly())) {
            keysToQuery = result.stream()
                    .map(FlowableProcessDefinition::getKey)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
        }

        if (keysToQuery != null) {
            Map<String, FlowableProcessDefinition> matchingDefinitions =
                    loadDefinitionsByKeys(client, filter, keysToQuery, tenantId);
            result.removeIf(definition -> !matchingDefinitions.containsKey(definition.getId()));
        }
        return result;
    }

    protected Map<String, FlowableProcessDefinition> loadDefinitionsByIds(
            FlowableProcessApiClient client,
            ProcessDefinitionFilter filter,
            @Nullable String tenantId) {
        Map<String, FlowableProcessDefinition> result = new LinkedHashMap<>();
        List<String> ids = filter.getIdIn().stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        for (String id : ids) {
            FlowableProcessDefinition definition = getDefinitionForTenant(client, id, tenantId);
            if (definition != null) {
                result.putIfAbsent(definition.getId(), definition);
            }
        }
        return result;
    }

    protected Map<String, FlowableProcessDefinition> loadDefinitionsByKeys(
            FlowableProcessApiClient client,
            ProcessDefinitionFilter filter,
            Collection<String> keys,
            @Nullable String tenantId) {
        Map<String, FlowableProcessDefinition> result = new LinkedHashMap<>();
        for (String key : keys.stream().filter(Objects::nonNull).distinct().toList()) {
            if (StringUtils.isNotBlank(filter.getKey()) && !filter.getKey().equals(key)) {
                continue;
            }
            ProcessDefinitionFilter keyFilter = copyFilterForKey(filter, key);
            for (FlowableProcessDefinition definition : loadAllDefinitionPages(client, keyFilter, null, tenantId)) {
                result.putIfAbsent(definition.getId(), definition);
            }
        }
        return result;
    }

    protected ProcessDefinitionFilter copyFilterForKey(ProcessDefinitionFilter source, String key) {
        ProcessDefinitionFilter target = new ProcessDefinitionFilter();
        target.setKey(key);
        target.setKeyLike(source.getKeyLike());
        target.setNameLike(source.getNameLike());
        target.setVersion(source.getVersion());
        target.setDeploymentId(source.getDeploymentId());
        target.setLatestVersionOnly(source.getLatestVersionOnly());
        target.setState(source.getState());
        return target;
    }

    protected boolean matchesNonLatestFilters(FlowableProcessDefinition definition,
                                              @Nullable ProcessDefinitionFilter filter,
                                              @Nullable String tenantId) {
        if (tenantId != null && !tenantId.equals(definition.getTenantId())) {
            return false;
        }
        if (filter == null) {
            return true;
        }
        if (StringUtils.isNotBlank(filter.getKey()) && !filter.getKey().equals(definition.getKey())) {
            return false;
        }
        if (StringUtils.isNotBlank(filter.getKeyLike())
                && !matchesLike(definition.getKey(), filter.getKeyLike())) {
            return false;
        }
        if (StringUtils.isNotBlank(filter.getNameLike())
                && !matchesLike(definition.getName(), filter.getNameLike())) {
            return false;
        }
        if (filter.getVersion() != null && !filter.getVersion().equals(definition.getVersion())) {
            return false;
        }
        if (StringUtils.isNotBlank(filter.getDeploymentId())
                && !filter.getDeploymentId().equals(definition.getDeploymentId())) {
            return false;
        }
        if (filter.getState() == ProcessDefinitionState.ACTIVE && !Boolean.FALSE.equals(definition.getSuspended())) {
            return false;
        }
        return filter.getState() != ProcessDefinitionState.SUSPENDED
                || Boolean.TRUE.equals(definition.getSuspended());
    }

    /**
     * Matches the same wrapped SQL LIKE pattern sent to Flowable ({@code %value%}), including user-supplied wildcards.
     */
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

    protected List<FlowableProcessDefinition> sortDefinitions(List<FlowableProcessDefinition> definitions,
                                                              @Nullable Sort sort) {
        FlowableQueries.FlowableListQuery query = FlowableQueries.list(0, 1, sort, SORT_PROPERTIES);
        if (query.sort() == null) {
            return definitions;
        }

        Comparator<FlowableProcessDefinition> comparator = switch (query.sort()) {
            case "name" -> definitionComparator(FlowableProcessDefinition::getName);
            case "key" -> definitionComparator(FlowableProcessDefinition::getKey);
            case "version" -> definitionComparator(FlowableProcessDefinition::getVersion);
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

    protected <T extends Comparable<? super T>> Comparator<FlowableProcessDefinition> definitionComparator(
            Function<FlowableProcessDefinition, T> propertyExtractor) {
        return Comparator.comparing(propertyExtractor, Comparator.nullsFirst(Comparator.naturalOrder()));
    }

    protected List<FlowableProcessDefinition> pageDefinitions(List<FlowableProcessDefinition> definitions,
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

    protected List<ProcessDefinitionData> map(@Nullable Collection<FlowableProcessDefinition> definitions) {
        if (definitions == null) {
            return List.of();
        }
        return definitions.stream()
                .map(processDefinitionMapper::toProcessDefinitionData)
                .toList();
    }

    protected boolean hasListEmulationFilter(@Nullable ProcessDefinitionFilter filter) {
        return filter != null && (CollectionUtils.isNotEmpty(filter.getIdIn())
                || CollectionUtils.isNotEmpty(filter.getKeyIn()));
    }

    protected void warnIfVersionTagIgnored(@Nullable ProcessDefinitionFilter filter) {
        if (filter != null && StringUtils.isNotBlank(filter.getVersionTag())) {
            log.warn("Flowable does not support process definition version tags; ignoring versionTag '{}'",
                    filter.getVersionTag());
        }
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
    protected Boolean suspendedFilter(@Nullable ProcessDefinitionFilter filter) {
        if (filter == null || filter.getState() == null) {
            return null;
        }
        return filter.getState() == ProcessDefinitionState.SUSPENDED;
    }

    @Nullable
    protected Boolean latestFilter(@Nullable ProcessDefinitionFilter filter) {
        return filter != null && Boolean.TRUE.equals(filter.getLatestVersionOnly()) ? Boolean.TRUE : null;
    }

    protected boolean isNotFound(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof FeignException feignException && feignException.status() == 404) {
                return true;
            }
            if (current instanceof RemoteProcessEngineException remoteException
                    && (StringUtils.equalsIgnoreCase(remoteException.getEngineExceptionType(), "Not found")
                    || StringUtils.containsIgnoreCase(remoteException.getResponseMessage(), "Could not find"))) {
                return true;
            }
            Throwable cause = current.getCause();
            if (cause == current) {
                break;
            }
            current = cause;
        }
        return false;
    }
}
