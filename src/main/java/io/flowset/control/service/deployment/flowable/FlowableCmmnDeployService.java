/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment.flowable;

import feign.FeignException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.restsupport.flowable.ByteArrayMultipartFile;
import io.flowset.control.restsupport.flowable.FlowableCaseDefinition;
import io.flowset.control.restsupport.flowable.FlowableCmmnDeployment;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableCmmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableFeignErrors;
import io.flowset.control.service.cmmn.impl.FlowableCmmnClientFactory;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Deploys a single CMMN file to Flowable CMMN REST ({@code /cmmn-repository/deployments}).
 */
@Service("control_FlowableCmmnDeployService")
@Slf4j
public class FlowableCmmnDeployService {

    protected static final int CASE_DEFINITIONS_PAGE_SIZE = 500;

    protected final FlowableCmmnClientFactory cmmnClientFactory;
    protected final FlowableCmmnXmlPreprocessor xmlPreprocessor;

    public FlowableCmmnDeployService(FlowableCmmnClientFactory cmmnClientFactory,
                                     FlowableCmmnXmlPreprocessor xmlPreprocessor) {
        this.cmmnClientFactory = cmmnClientFactory;
        this.xmlPreprocessor = xmlPreprocessor;
    }

    public FlowableCmmnDeployResult deploy(String resourceName, byte[] rawContent, @Nullable String tenantId) {
        byte[] prepared;
        try {
            prepared = xmlPreprocessor.prepareForDeploy(rawContent);
        } catch (RemoteProcessEngineException e) {
            throw e.withResponseMessage("[" + resourceName + "] " + e.getMessage());
        }
        try {
            FlowableCmmnApiClient client = cmmnClientFactory.createClient();
            MultipartFile file = new ByteArrayMultipartFile(resourceName, prepared);
            ResponseEntity<FlowableCmmnDeployment> response =
                    client.createDeployment(file, blankToNull(tenantId));
            FlowableCmmnDeployment body = response != null ? response.getBody() : null;
            if (body == null || StringUtils.isBlank(body.getId())) {
                log.warn("Flowable CMMN deploy of '{}' returned empty deployment id", resourceName);
                return new FlowableCmmnDeployResult(null, List.of());
            }
            List<String> caseDefinitionIds =
                    loadCaseDefinitionIds(client, body.getId(), blankToNull(tenantId));
            return new FlowableCmmnDeployResult(body.getId(), caseDefinitionIds);
        } catch (RuntimeException e) {
            throw mapDeployFailure(resourceName, e);
        }
    }

    protected List<String> loadCaseDefinitionIds(FlowableCmmnApiClient client,
                                                   String deploymentId,
                                                   @Nullable String tenantId) {
        List<String> ids = new ArrayList<>();
        int start = 0;
        while (true) {
            ResponseEntity<FlowableDataResponse<FlowableCaseDefinition>> response = client.listCaseDefinitions(
                    null, null, null, null, null, null, null, null,
                    deploymentId,
                    blankToNull(tenantId),
                    null,
                    start,
                    CASE_DEFINITIONS_PAGE_SIZE,
                    null,
                    null);
            FlowableDataResponse<FlowableCaseDefinition> body = response != null ? response.getBody() : null;
            List<FlowableCaseDefinition> data = body != null ? body.getData() : null;
            if (data == null || data.isEmpty()) {
                return ids;
            }
            data.stream()
                    .filter(Objects::nonNull)
                    .map(FlowableCaseDefinition::getId)
                    .filter(StringUtils::isNotBlank)
                    .forEach(ids::add);
            if (data.size() < CASE_DEFINITIONS_PAGE_SIZE) {
                return ids;
            }
            start += data.size();
        }
    }

    protected RemoteProcessEngineException mapDeployFailure(String resourceName, RuntimeException error) {
        if (error instanceof RemoteProcessEngineException remote) {
            String prefix = "[" + resourceName + "] ";
            String message = StringUtils.defaultIfBlank(remote.getResponseMessage(), remote.getMessage());
            return remote.withResponseMessage(prefix + message);
        }
        if (error instanceof FeignException feign) {
            String detail = extractFeignMessage(feign);
            return new RemoteProcessEngineException("CMMN deployment failed for " + resourceName)
                    .withHttpStatus(feign.status())
                    .withResponseMessage("[" + resourceName + "] " + detail);
        }
        if (FlowableFeignErrors.isNotFound(error)) {
            return new RemoteProcessEngineException("CMMN API is not available")
                    .withResponseMessage("[" + resourceName
                            + "] CMMN REST API is not reachable. Enable the CMMN engine on the Flowable instance.");
        }
        return new RemoteProcessEngineException("CMMN deployment failed for " + resourceName, error)
                .withResponseMessage("[" + resourceName + "] " + StringUtils.defaultString(error.getMessage()));
    }

    @Nullable
    protected static String blankToNull(@Nullable String value) {
        return StringUtils.isNotBlank(value) ? value : null;
    }

    protected String extractFeignMessage(FeignException feign) {
        String content = feign.contentUTF8();
        if (StringUtils.isNotBlank(content)) {
            return content.length() > 500 ? content.substring(0, 500) + "…" : content;
        }
        return feign.getMessage() != null ? feign.getMessage() : "HTTP " + feign.status();
    }

    public record FlowableCmmnDeployResult(@Nullable String deploymentId, List<String> caseDefinitionIds) {
    }
}