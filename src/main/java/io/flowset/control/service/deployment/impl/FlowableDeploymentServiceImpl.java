/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment.impl;

import feign.FeignException;
import feign.utils.ExceptionUtils;
import io.flowset.control.entity.deployment.DeploymentData;
import io.flowset.control.entity.deployment.DeploymentResource;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.DeploymentFilter;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableDeploymentMapper;
import io.flowset.control.mapper.FlowableDeploymentResourceMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.ByteArrayMultipartFile;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableDeployment;
import io.flowset.control.restsupport.flowable.FlowableDeploymentResource;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableFeignErrors;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessDefinition;
import io.flowset.control.restsupport.flowable.FlowableQueries;
import io.flowset.control.service.deployment.CreatedDeployment;
import io.flowset.control.service.deployment.DeploymentContext;
import io.flowset.control.service.deployment.DeploymentFileOutcome;
import io.flowset.control.service.deployment.DeploymentFileOutcome.DeploymentFileOutcomeKind;
import io.flowset.control.service.deployment.DeploymentLoadContext;
import io.flowset.control.service.deployment.DeploymentService;
import io.flowset.control.service.deployment.flowable.FlowableCmmnDeployService;
import io.flowset.control.service.deployment.flowable.FlowableCmmnDeployService.FlowableCmmnDeployResult;
import io.flowset.control.service.deployment.flowable.FlowableCmmnXmlPreprocessor;
import io.flowset.control.service.deployment.flowable.FlowableDmnDeployService;
import io.flowset.control.service.deployment.flowable.FlowableDmnDeployService.FlowableDmnDeployResult;
import io.flowset.control.service.deployment.flowable.FlowableDmnXmlPreprocessor;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineServiceDelegate;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.jmix.core.Sort;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static io.flowset.control.util.ExceptionUtils.isConnectionError;

/**
 * Flowable deployment adapter. Flowable has no deployment-id, time-range, or tenant-list list parameters, so those
 * filters are emulated client-side. Unsupported write options are ignored with a warning.
 */
@EngineServiceDelegate
@Service("control_FlowableDeploymentService")
@Slf4j
public class FlowableDeploymentServiceImpl implements DeploymentService {

    protected static final int UNPAGED_PAGE_SIZE = 500;
    protected static final Map<String, String> SORT_PROPERTIES = Map.of(
            "id", "id",
            "deploymentId", "id",
            "name", "name",
            "time", "deployTime",
            "deploymentTime", "deployTime",
            "tenantId", "tenantId");

    protected final EngineService engineService;
    protected final FeignClientProvider feignClientProvider;
    protected final EngineAuthenticator engineAuthenticator;
    protected final FlowableFeignErrorDecoder errorDecoder;
    protected final EngineTenantProvider engineTenantProvider;
    protected final FlowableDeploymentMapper deploymentMapper;
    protected final FlowableDeploymentResourceMapper resourceMapper;
    protected final FlowableDmnDeployService dmnDeployService;
    protected final FlowableCmmnDeployService cmmnDeployService;

    public FlowableDeploymentServiceImpl(EngineService engineService,
                                         FeignClientProvider feignClientProvider,
                                         EngineAuthenticator engineAuthenticator,
                                         FlowableFeignErrorDecoder errorDecoder,
                                         EngineTenantProvider engineTenantProvider,
                                         FlowableDeploymentMapper deploymentMapper,
                                         FlowableDeploymentResourceMapper resourceMapper,
                                         FlowableDmnDeployService dmnDeployService,
                                         FlowableCmmnDeployService cmmnDeployService) {
        this.engineService = engineService;
        this.feignClientProvider = feignClientProvider;
        this.engineAuthenticator = engineAuthenticator;
        this.errorDecoder = errorDecoder;
        this.engineTenantProvider = engineTenantProvider;
        this.deploymentMapper = deploymentMapper;
        this.resourceMapper = resourceMapper;
        this.dmnDeployService = dmnDeployService;
        this.cmmnDeployService = cmmnDeployService;
    }

    @Override
    public CreatedDeployment createDeployment(DeploymentContext context) {
        if (context == null || context.getResources() == null || context.getResources().isEmpty()) {
            throw new IllegalArgumentException("At least one resource is required to create a deployment");
        }
        try {
            if (context.isSkipUnchangedResources()) {
                log.warn("Flowable does not support duplicate filtering; ignoring skipUnchangedResources");
            }
            List<ResourceEntry> allEntries = readResourceEntries(context);
            List<ResourceEntry> dmnEntries = allEntries.stream()
                    .filter(entry -> FlowableDmnXmlPreprocessor.isDmnFileName(entry.name()))
                    .toList();
            List<ResourceEntry> cmmnEntries = allEntries.stream()
                    .filter(entry -> FlowableCmmnXmlPreprocessor.isCmmnFileName(entry.name()))
                    .toList();
            List<ResourceEntry> processEntries = allEntries.stream()
                    .filter(entry -> !FlowableDmnXmlPreprocessor.isDmnFileName(entry.name())
                            && !FlowableCmmnXmlPreprocessor.isCmmnFileName(entry.name()))
                    .toList();

            String tenantId = blankToNull(engineTenantProvider.getCurrentUserTenantId());
            List<DeploymentFileOutcome> fileOutcomes = new ArrayList<>();
            List<String> processDefinitionIds = new ArrayList<>();
            List<String> decisionDefinitionIds = new ArrayList<>();
            List<String> caseDefinitionIds = new ArrayList<>();

            String primaryId = null;
            String primaryName = null;
            Instant primaryTime = null;

            if (!processEntries.isEmpty()) {
                CreatedDeployment processResult = deployProcessResources(processEntries, context, tenantId);
                primaryId = processResult.getId();
                primaryName = processResult.getName();
                primaryTime = processResult.getDeploymentTime();
                processDefinitionIds.addAll(processResult.getDeployedProcessDefinitions());
                for (ResourceEntry entry : processEntries) {
                    fileOutcomes.add(new DeploymentFileOutcome(entry.name(),
                            DeploymentFileOutcomeKind.PROCESS_DEPLOYMENT,
                            processResult.getId(),
                            null));
                }
            }

            for (ResourceEntry dmnEntry : dmnEntries) {
                FlowableDmnDeployResult dmnResult = dmnDeployService.deploy(
                        dmnEntry.name(), dmnEntry.content(), tenantId);
                decisionDefinitionIds.addAll(dmnResult.decisionDefinitionIds());
                String detail = dmnResult.decisionDefinitionIds().isEmpty()
                        ? null
                        : String.join(", ", dmnResult.decisionDefinitionIds());
                fileOutcomes.add(new DeploymentFileOutcome(dmnEntry.name(),
                        DeploymentFileOutcomeKind.DMN_DEPLOYMENT,
                        dmnResult.deploymentId(),
                        detail));
                if (primaryId == null) {
                    primaryId = dmnResult.deploymentId();
                }
            }

            for (ResourceEntry cmmnEntry : cmmnEntries) {
                FlowableCmmnDeployResult cmmnResult = cmmnDeployService.deploy(
                        cmmnEntry.name(), cmmnEntry.content(), tenantId);
                caseDefinitionIds.addAll(cmmnResult.caseDefinitionIds());
                String detail = cmmnResult.caseDefinitionIds().isEmpty()
                        ? null
                        : String.join(", ", cmmnResult.caseDefinitionIds());
                fileOutcomes.add(new DeploymentFileOutcome(cmmnEntry.name(),
                        DeploymentFileOutcomeKind.CMMN_DEPLOYMENT,
                        cmmnResult.deploymentId(),
                        detail));
                if (primaryId == null) {
                    primaryId = cmmnResult.deploymentId();
                }
            }

            return new CreatedDeployment(
                    primaryId,
                    primaryName,
                    primaryTime,
                    processDefinitionIds,
                    decisionDefinitionIds,
                    caseDefinitionIds,
                    fileOutcomes);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (isConnectionError(rootCause)) {
                log.error("Unable to create deployment '{}' because of connection error: {}",
                        getDeploymentLogName(context), e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), 1, e.getMessage());
            }
            throw e;
        }
    }

    protected CreatedDeployment deployProcessResources(List<ResourceEntry> processEntries,
                                                       DeploymentContext context,
                                                       @Nullable String tenantId) {
        MultipartFile file = buildDeploymentFile(processEntries);
        FlowableProcessApiClient client = createClient();
        String deploymentName = blankToNull(context.getDeploymentName());

        ResponseEntity<FlowableDeployment> response =
                client.createDeployment(file, deploymentName, tenantId);
        FlowableDeployment deployment = response != null ? response.getBody() : null;
        if (deployment == null) {
            log.warn("Flowable returned an empty process deployment response");
            return new CreatedDeployment(null, null, null, List.of(), List.of(), List.of());
        }

        String deploymentId = deployment.getId();
        List<String> processDefinitionIds = List.of();
        if (StringUtils.isNotBlank(deploymentId)) {
            try {
                processDefinitionIds = loadDeployedProcessDefinitionIds(client, deploymentId);
            } catch (RuntimeException e) {
                log.warn("Unable to load process definitions for deployed deployment '{}': {}",
                        deploymentId, e.getMessage());
            }
        }

        return new CreatedDeployment(
                deploymentId,
                deployment.getName(),
                toInstant(deployment.getDeploymentTime()),
                processDefinitionIds,
                List.of(),
                List.of());
    }

    protected List<ResourceEntry> readResourceEntries(DeploymentContext context) {
        Map<String, InputStream> resources = context.getResources();
        List<ResourceEntry> entries = new ArrayList<>(resources.size());
        for (Map.Entry<String, InputStream> resource : resources.entrySet()) {
            entries.add(new ResourceEntry(resource.getKey(), readAllBytes(resource.getValue())));
        }
        return entries;
    }

    @Override
    public List<DeploymentData> findAll(DeploymentLoadContext context) {
        try {
            DeploymentFilter filter = context.getFilter();
            warnIfSourceIgnored(filter);
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            if (isWithoutTenantIdUnderCurrentTenant(filter, tenantId)) {
                return List.of();
            }
            FlowableProcessApiClient client = createClient();

            if (requiresClientFiltering(filter)) {
                List<FlowableDeployment> deployments = loadEmulatedDeployments(client, filter, tenantId);
                deployments = applyClientSorting(deployments, context.getSort());
                deployments = applyClientPaging(deployments, context.getFirstResult(), context.getMaxResults());
                return mapDeployments(deployments);
            }

            if (context.getFirstResult() != null && context.getMaxResults() != null) {
                FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                        context.getFirstResult(), context.getMaxResults(), context.getSort(), SORT_PROPERTIES);
                FlowableDataResponse<FlowableDeployment> response = loadPage(client, page, filter, tenantId);
                return mapDeployments(response.getData());
            }
            return loadAllPages(client, filter, context.getSort(), tenantId);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load deployments because BPM engine not selected");
                return List.of();
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load deployments because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), 1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public long getCount(@Nullable DeploymentFilter filter) {
        try {
            warnIfSourceIgnored(filter);
            String tenantId = engineTenantProvider.getCurrentUserTenantId();
            if (isWithoutTenantIdUnderCurrentTenant(filter, tenantId)) {
                return 0L;
            }
            FlowableProcessApiClient client = createClient();

            if (requiresClientFiltering(filter)) {
                return loadEmulatedDeployments(client, filter, tenantId).size();
            }

            FlowableDataResponse<FlowableDeployment> response = loadPage(
                    client, FlowableQueries.list(0, 1), filter, tenantId);
            return response.getTotal();
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to get count of deployments because BPM engine not selected");
                return 0L;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to get count of deployments because of connection error: {}", e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), 1, e.getMessage());
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public DeploymentData findById(String deploymentId) {
        try {
            FlowableProcessApiClient client = createClient();
            FlowableDeployment deployment = getDeploymentForTenant(
                    client, deploymentId, engineTenantProvider.getCurrentUserTenantId());
            return deployment != null ? deploymentMapper.toDeploymentData(deployment) : null;
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load deployment by id '{}' because BPM engine not selected", deploymentId);
                return null;
            }
            if (isNotFound(e)) {
                log.warn("Unable to load deployment by id '{}' because deployment does not exist", deploymentId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load deployment by id '{}' because of connection error: {}",
                        deploymentId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), 1, e.getMessage());
            }
            throw e;
        }
    }

    @Override
    public List<DeploymentResource> getDeploymentResources(String deploymentId) {
        try {
            FlowableProcessApiClient client = createClient();
            FlowableDeployment deployment = getDeploymentForTenant(
                    client, deploymentId, engineTenantProvider.getCurrentUserTenantId());
            if (deployment == null) {
                return List.of();
            }

            ResponseEntity<List<FlowableDeploymentResource>> response = client.getDeploymentResources(deploymentId);
            List<FlowableDeploymentResource> body = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || body == null) {
                return List.of();
            }
            return body.stream()
                    .filter(Objects::nonNull)
                    .map(resource -> resourceMapper.toDeploymentResource(resource, deploymentId))
                    .filter(Objects::nonNull)
                    .toList();
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load deployment resources for deployment '{}' because BPM engine not selected",
                        deploymentId);
                return List.of();
            }
            if (isNotFound(e)) {
                log.warn("Unable to find deployment with id '{}' while loading resources", deploymentId);
                return List.of();
            }
            throw e;
        }
    }

    @Nullable
    @Override
    public Resource getDeploymentResourceData(String deploymentId, String resourceId) {
        try {
            FlowableProcessApiClient client = createClient();
            FlowableDeployment deployment = getDeploymentForTenant(
                    client, deploymentId, engineTenantProvider.getCurrentUserTenantId());
            if (deployment == null) {
                return null;
            }

            BpmEngine engine = engineService.getSelectedEngine();
            if (engine == null) {
                throw new EngineNotSelectedException("BPM engine not selected");
            }
            URI resourceDataUri = buildResourceDataUri(engine, deploymentId, resourceId);
            ResponseEntity<byte[]> response = client.getDeploymentResourceData(resourceDataUri);
            byte[] body = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || body == null) {
                return null;
            }
            return new ByteArrayResource(body);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (rootCause instanceof EngineNotSelectedException) {
                log.warn("Unable to load deployment resource data for deployment '{}' because BPM engine not selected",
                        deploymentId);
                return null;
            }
            if (isConnectionError(rootCause)) {
                log.error("Unable to load deployment resource data for deployment '{}' because of connection error: {}",
                        deploymentId, e.getMessage());
                throw e;
            }
            if (isNotFound(e)) {
                log.warn("Unable to load deployment resource '{}' for deployment '{}' because resource does not exist",
                        resourceId, deploymentId);
                return null;
            }
            throw e;
        }
    }

    @Override
    public void deleteById(String deploymentId, boolean deleteAllRelatedInstances, boolean skipCustomListeners,
                           boolean skipIoMappings) {
        try {
            if (skipCustomListeners || skipIoMappings) {
                log.warn("Flowable REST does not support skipCustomListeners/skipIoMappings; ignoring them "
                        + "for deployment '{}'", deploymentId);
            } else {
                log.debug("Deleting deployment '{}' with cascade={}", deploymentId, deleteAllRelatedInstances);
            }
            FlowableProcessApiClient client = createClient();
            client.deleteDeployment(deploymentId, deleteAllRelatedInstances);
        } catch (Exception e) {
            Throwable rootCause = ExceptionUtils.getRootCause(e);
            if (isConnectionError(rootCause)) {
                log.error("Unable to delete deployment by id '{}' because of connection error: {}",
                        deploymentId, e.getMessage());
                throw new EngineConnectionFailedException(e.getMessage(), 1, e.getMessage());
            }
            throw e;
        }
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

    protected MultipartFile buildDeploymentFile(List<ResourceEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            throw new IllegalArgumentException("At least one resource is required to create a deployment");
        }

        if (entries.size() == 1) {
            ResourceEntry only = entries.getFirst();
            if (isBpmnResource(only.name()) || isArchiveResource(only.name())) {
                return new ByteArrayMultipartFile(only.name(), only.content());
            }
            return new ByteArrayMultipartFile(archiveName(only.name()), zipResources(entries));
        }

        return new ByteArrayMultipartFile(archiveName(entries.getFirst().name()), zipResources(entries));
    }

    protected List<String> loadDeployedProcessDefinitionIds(FlowableProcessApiClient client,
                                                            String deploymentId) {
        List<String> ids = new ArrayList<>();
        int start = 0;
        int loadedRows = 0;
        while (true) {
            ResponseEntity<FlowableDataResponse<FlowableProcessDefinition>> response = client.listProcessDefinitions(
                    start, UNPAGED_PAGE_SIZE, null, null, null, null, null, null,
                    deploymentId, null, null, null);
            FlowableDataResponse<FlowableProcessDefinition> body = response != null ? response.getBody() : null;
            List<FlowableProcessDefinition> data = body != null ? body.getData() : null;
            if (data == null || data.isEmpty()) {
                return ids;
            }

            data.stream()
                    .filter(Objects::nonNull)
                    .map(FlowableProcessDefinition::getId)
                    .filter(Objects::nonNull)
                    .forEach(ids::add);
            loadedRows += data.size();
            if (data.size() < UNPAGED_PAGE_SIZE || loadedRows >= body.getTotal()) {
                return ids;
            }
            start += data.size();
        }
    }

    @Nullable
    protected Instant toInstant(@Nullable String deploymentTime) {
        if (StringUtils.isBlank(deploymentTime)) {
            return null;
        }
        OffsetDateTime time = deploymentMapper.parseDeploymentTime(deploymentTime);
        return time != null ? time.toInstant() : null;
    }

    protected String getDeploymentLogName(DeploymentContext context) {
        if (StringUtils.isNotBlank(context.getDeploymentName())) {
            return context.getDeploymentName();
        }
        return String.join(", ", context.getResources().keySet());
    }

    @Nullable
    protected String blankToNull(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? value : null;
    }

    protected boolean isBpmnResource(@Nullable String resourceName) {
        return resourceName != null
                && (resourceName.endsWith(".bpmn") || resourceName.endsWith(".bpmn20.xml"));
    }

    protected boolean isArchiveResource(@Nullable String resourceName) {
        if (resourceName == null) {
            return false;
        }
        String lowerCase = resourceName.toLowerCase(Locale.ROOT);
        return lowerCase.endsWith(".zip") || lowerCase.endsWith(".bar");
    }

    protected String archiveName(@Nullable String resourceName) {
        String normalized = resourceName != null ? resourceName.replace('\\', '/') : "";
        int lastSlash = normalized.lastIndexOf('/');
        String base = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        int extensionIndex = base.lastIndexOf('.');
        if (extensionIndex >= 0) {
            base = base.substring(0, extensionIndex);
        }
        return StringUtils.isNotBlank(base) ? base + ".zip" : "deployment.zip";
    }

    protected byte[] zipResources(List<ResourceEntry> resources) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            for (ResourceEntry resource : resources) {
                zip.putNextEntry(new ZipEntry(normalizeZipEntryName(resource.name())));
                zip.write(resource.content());
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to create deployment archive", e);
        }
        return output.toByteArray();
    }

    protected String normalizeZipEntryName(@Nullable String resourceName) {
        String normalized = resourceName != null ? resourceName.replace('\\', '/') : "";
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        return normalized;
    }

    protected byte[] readAllBytes(@Nullable InputStream stream) {
        if (stream == null) {
            throw new IllegalArgumentException("Deployment resource content must not be null");
        }
        try {
            return stream.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to read deployment resource content", e);
        }
    }

    protected record ResourceEntry(String name, byte[] content) {
    }

    protected List<DeploymentData> loadAllPages(FlowableProcessApiClient client,
                                                @Nullable DeploymentFilter filter,
                                                @Nullable Sort sort,
                                                @Nullable String tenantId) {
        return mapDeployments(loadAllDeploymentPages(client, filter, sort, tenantId));
    }

    protected List<FlowableDeployment> loadAllDeploymentPages(FlowableProcessApiClient client,
                                                              @Nullable DeploymentFilter filter,
                                                              @Nullable Sort sort,
                                                              @Nullable String tenantId) {
        List<FlowableDeployment> result = new ArrayList<>();
        int start = 0;
        while (true) {
            FlowableQueries.FlowableListQuery page = FlowableQueries.list(
                    start, UNPAGED_PAGE_SIZE, sort, SORT_PROPERTIES);
            FlowableDataResponse<FlowableDeployment> response = loadPage(client, page, filter, tenantId);
            List<FlowableDeployment> data = response.getData();
            result.addAll(data);

            if (data.isEmpty() || result.size() >= response.getTotal() || data.size() < UNPAGED_PAGE_SIZE) {
                return result;
            }
            start += data.size();
        }
    }

    protected FlowableDataResponse<FlowableDeployment> loadPage(
            FlowableProcessApiClient client,
            FlowableQueries.FlowableListQuery page,
            @Nullable DeploymentFilter filter,
            @Nullable String tenantId) {
        ResponseEntity<FlowableDataResponse<FlowableDeployment>> response = client.listDeployments(
                page.start(),
                page.size(),
                page.sort(),
                page.order(),
                likeFilter(filter != null ? filter.getNameLike() : null),
                tenantId,
                withoutTenantIdFilter(filter));

        FlowableDataResponse<FlowableDeployment> body = response.getBody();
        if (body == null) {
            body = new FlowableDataResponse<>();
        }
        if (body.getData() == null) {
            body.setData(List.of());
        }
        return body;
    }

    protected List<FlowableDeployment> loadEmulatedDeployments(FlowableProcessApiClient client,
                                                               @Nullable DeploymentFilter filter,
                                                               @Nullable String tenantId) {
        if (filter != null && StringUtils.isNotBlank(filter.getDeploymentId())) {
            FlowableDeployment deployment = getDeploymentForTenant(client, filter.getDeploymentId(), tenantId);
            if (deployment == null || !matchesClientFilters(deployment, filter, tenantId)) {
                return new ArrayList<>();
            }
            List<FlowableDeployment> single = new ArrayList<>();
            single.add(deployment);
            return single;
        }

        List<FlowableDeployment> result = new ArrayList<>(loadAllDeploymentPages(client, filter, null, tenantId));
        result.removeIf(deployment -> !matchesClientFilters(deployment, filter, tenantId));
        return result;
    }

    @Nullable
    protected FlowableDeployment getDeploymentForTenant(FlowableProcessApiClient client,
                                                         String deploymentId,
                                                         @Nullable String tenantId) {
        try {
            ResponseEntity<FlowableDeployment> response = client.getDeployment(deploymentId);
            FlowableDeployment deployment = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || deployment == null) {
                return null;
            }
            if (tenantId != null && !tenantId.equals(deployment.getTenantId())) {
                return null;
            }
            return deployment;
        } catch (RuntimeException e) {
            if (isNotFound(e)) {
                return null;
            }
            throw e;
        }
    }

    protected boolean requiresClientFiltering(@Nullable DeploymentFilter filter) {
        return filter != null && (StringUtils.isNotBlank(filter.getDeploymentId())
                || filter.getDeploymentAfter() != null
                || filter.getDeploymentBefore() != null
                || CollectionUtils.isNotEmpty(filter.getTenantIdIn()));
    }

    protected boolean matchesClientFilters(FlowableDeployment deployment,
                                           @Nullable DeploymentFilter filter,
                                           @Nullable String tenantId) {
        if (tenantId != null && !tenantId.equals(deployment.getTenantId())) {
            return false;
        }
        if (filter == null) {
            return true;
        }
        if (StringUtils.isNotBlank(filter.getDeploymentId())
                && !filter.getDeploymentId().equals(deployment.getId())) {
            return false;
        }
        if (StringUtils.isNotBlank(filter.getNameLike())
                && !matchesLike(deployment.getName(), filter.getNameLike())) {
            return false;
        }
        if (filter.getDeploymentAfter() != null) {
            OffsetDateTime deploymentTime = parseDeploymentTime(deployment.getDeploymentTime());
            if (deploymentTime == null
                    || !deploymentTime.toInstant().isAfter(filter.getDeploymentAfter().toInstant())) {
                return false;
            }
        }
        if (filter.getDeploymentBefore() != null) {
            OffsetDateTime deploymentTime = parseDeploymentTime(deployment.getDeploymentTime());
            if (deploymentTime == null
                    || !deploymentTime.toInstant().isBefore(filter.getDeploymentBefore().toInstant())) {
                return false;
            }
        }
        if (CollectionUtils.isNotEmpty(filter.getTenantIdIn())
                && !filter.getTenantIdIn().contains(deployment.getTenantId())) {
            return false;
        }
        if (Boolean.TRUE.equals(filter.getWithoutTenantId()) && deployment.getTenantId() != null) {
            return false;
        }
        return true;
    }

    protected List<FlowableDeployment> applyClientSorting(List<FlowableDeployment> rows, @Nullable Sort sort) {
        FlowableQueries.FlowableListQuery query = FlowableQueries.list(0, 1, sort, SORT_PROPERTIES);
        Comparator<FlowableDeployment> comparator;
        if (query.sort() == null) {
            comparator = deploymentComparator(FlowableDeployment::getId);
        } else {
            comparator = switch (query.sort()) {
                case "id" -> deploymentComparator(FlowableDeployment::getId);
                case "name" -> deploymentComparator(FlowableDeployment::getName);
                case "deployTime" -> deploymentTimeComparator();
                case "tenantId" -> deploymentComparator(FlowableDeployment::getTenantId);
                default -> deploymentComparator(FlowableDeployment::getId);
            };
            if (FlowableQueries.ORDER_DESC.equals(query.order())) {
                comparator = comparator.reversed();
            }
        }
        return rows.stream().sorted(comparator).toList();
    }

    protected <T extends Comparable<? super T>> Comparator<FlowableDeployment> deploymentComparator(
            Function<FlowableDeployment, T> propertyExtractor) {
        return Comparator.comparing(propertyExtractor, Comparator.nullsFirst(Comparator.naturalOrder()));
    }

    protected Comparator<FlowableDeployment> deploymentTimeComparator() {
        return (left, right) -> {
            OffsetDateTime leftTime = parseDeploymentTime(left.getDeploymentTime());
            OffsetDateTime rightTime = parseDeploymentTime(right.getDeploymentTime());
            if (leftTime == null && rightTime == null) {
                return 0;
            }
            if (leftTime == null) {
                return -1;
            }
            if (rightTime == null) {
                return 1;
            }
            return leftTime.toInstant().compareTo(rightTime.toInstant());
        };
    }

    protected List<FlowableDeployment> applyClientPaging(List<FlowableDeployment> rows,
                                                         @Nullable Integer firstResult,
                                                         @Nullable Integer maxResults) {
        if (firstResult == null || maxResults == null) {
            return rows;
        }
        FlowableQueries.list(firstResult, maxResults);

        int fromIndex = Math.min(firstResult, rows.size());
        long requestedEnd = (long) firstResult + maxResults;
        int toIndex = (int) Math.min(requestedEnd, rows.size());
        return rows.subList(fromIndex, toIndex);
    }

    protected List<DeploymentData> mapDeployments(@Nullable Collection<FlowableDeployment> rows) {
        if (rows == null) {
            return List.of();
        }
        return rows.stream()
                .map(deploymentMapper::toDeploymentData)
                .toList();
    }

    protected boolean isWithoutTenantIdUnderCurrentTenant(@Nullable DeploymentFilter filter,
                                                          @Nullable String tenantId) {
        return filter != null && Boolean.TRUE.equals(filter.getWithoutTenantId()) && tenantId != null;
    }

    protected void warnIfSourceIgnored(@Nullable DeploymentFilter filter) {
        if (filter != null && StringUtils.isNotBlank(filter.getSource())) {
            log.warn("Flowable does not support deployment source filtering; ignoring source '{}'",
                    filter.getSource());
        }
    }

    @Nullable
    protected Boolean withoutTenantIdFilter(@Nullable DeploymentFilter filter) {
        return filter != null && Boolean.TRUE.equals(filter.getWithoutTenantId()) ? Boolean.TRUE : null;
    }

    protected URI buildResourceDataUri(BpmEngine engine, String deploymentId, String resourceName) {
        String baseUrl = StringUtils.removeEnd(engine.getBaseUrl(), "/");
        return URI.create(baseUrl
                + "/repository/deployments/" + encodePathSegment(deploymentId)
                + "/resourcedata/" + encodePathSegment(resourceName));
    }

    /**
     * Percent-encodes the value as one URI path segment using UTF-8 bytes. Unlike {@code URLEncoder}, a space becomes
     * {@code %20} rather than {@code +}; only RFC 3986 unreserved characters are left unencoded.
     */
    protected static String encodePathSegment(@Nullable String value) {
        if (value == null) {
            return "";
        }
        StringBuilder encoded = new StringBuilder();
        for (byte byteValue : value.getBytes(StandardCharsets.UTF_8)) {
            int unsigned = byteValue & 0xFF;
            char character = (char) unsigned;
            if (character >= 'a' && character <= 'z'
                    || character >= 'A' && character <= 'Z'
                    || character >= '0' && character <= '9'
                    || character == '-' || character == '.' || character == '_' || character == '~') {
                encoded.append(character);
            } else {
                encoded.append('%');
                encoded.append(Character.toUpperCase(Character.forDigit((unsigned >> 4) & 0xF, 16)));
                encoded.append(Character.toUpperCase(Character.forDigit(unsigned & 0xF, 16)));
            }
        }
        return encoded.toString();
    }

    @Nullable
    protected String textFilter(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? value : null;
    }

    @Nullable
    protected String likeFilter(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? "%" + value + "%" : null;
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

    @Nullable
    protected OffsetDateTime parseDeploymentTime(@Nullable String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        return OffsetDateTime.parse(value, FlowableDateFormats.OFFSET_DATE_TIME)
                .withOffsetSameInstant(ZoneOffset.UTC);
    }

    protected boolean isNotFound(Throwable error) {
        return FlowableFeignErrors.isNotFound(error);
    }
}
