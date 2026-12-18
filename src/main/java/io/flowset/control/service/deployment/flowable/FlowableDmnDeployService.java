/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment.flowable;

import feign.FeignException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.restsupport.flowable.ByteArrayMultipartFile;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableDecision;
import io.flowset.control.restsupport.flowable.FlowableDmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableDmnDeployment;
import io.flowset.control.restsupport.flowable.FlowableFeignErrors;
import io.flowset.control.service.decisiondefinition.impl.FlowableDmnClientFactory;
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
 * Deploys a single {@code .dmn} file to Flowable DMN REST ({@code /dmn-repository/deployments}).
 */
@Service("control_FlowableDmnDeployService")
@Slf4j
public class FlowableDmnDeployService {

    protected static final int DECISIONS_PAGE_SIZE = 500;

    protected final FlowableDmnClientFactory dmnClientFactory;
    protected final FlowableDmnXmlPreprocessor xmlPreprocessor;

    public FlowableDmnDeployService(FlowableDmnClientFactory dmnClientFactory,
                                    FlowableDmnXmlPreprocessor xmlPreprocessor) {
        this.dmnClientFactory = dmnClientFactory;
        this.xmlPreprocessor = xmlPreprocessor;
    }

    public FlowableDmnDeployResult deploy(String resourceName, byte[] rawContent, @Nullable String tenantId) {
        byte[] prepared;
        try {
            prepared = xmlPreprocessor.prepareForDeploy(rawContent);
        } catch (RemoteProcessEngineException e) {
            throw e.withResponseMessage("[" + resourceName + "] " + e.getMessage());
        }
        try {
            FlowableDmnApiClient client = dmnClientFactory.createClient();
            MultipartFile file = new ByteArrayMultipartFile(resourceName, prepared);
            ResponseEntity<FlowableDmnDeployment> response =
                    client.createDeployment(file, blankToNull(tenantId));
            FlowableDmnDeployment body = response != null ? response.getBody() : null;
            if (body == null || StringUtils.isBlank(body.getId())) {
                log.warn("Flowable DMN deploy of '{}' returned empty deployment id", resourceName);
                return new FlowableDmnDeployResult(null, List.of());
            }
            List<String> decisionIds = loadDecisionDefinitionIds(client, body.getId(), blankToNull(tenantId));
            return new FlowableDmnDeployResult(body.getId(), decisionIds);
        } catch (RuntimeException e) {
            throw mapDeployFailure(resourceName, e);
        }
    }

    protected List<String> loadDecisionDefinitionIds(FlowableDmnApiClient client,
                                                       String deploymentId,
                                                       @Nullable String tenantId) {
        List<String> ids = new ArrayList<>();
        int start = 0;
        while (true) {
            ResponseEntity<FlowableDataResponse<FlowableDecision>> response = client.listDecisions(
                    null, null, null, null, null, null, null, null, null,
                    null,
                    deploymentId,
                    null,
                    blankToNull(tenantId),
                    null,
                    null,
                    start,
                    DECISIONS_PAGE_SIZE,
                    null,
                    null);
            FlowableDataResponse<FlowableDecision> body = response != null ? response.getBody() : null;
            List<FlowableDecision> data = body != null ? body.getData() : null;
            if (data == null || data.isEmpty()) {
                return ids;
            }
            data.stream()
                    .filter(Objects::nonNull)
                    .map(FlowableDecision::getId)
                    .filter(StringUtils::isNotBlank)
                    .forEach(ids::add);
            if (data.size() < DECISIONS_PAGE_SIZE) {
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
            return new RemoteProcessEngineException("DMN deployment failed for " + resourceName)
                    .withHttpStatus(feign.status())
                    .withResponseMessage("[" + resourceName + "] " + detail);
        }
        if (FlowableFeignErrors.isNotFound(error)) {
            return new RemoteProcessEngineException("DMN API is not available")
                    .withResponseMessage("[" + resourceName
                            + "] DMN REST API is not reachable. Enable the DMN engine on the Flowable instance.");
        }
        return new RemoteProcessEngineException("DMN deployment failed for " + resourceName, error)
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

    public record FlowableDmnDeployResult(@Nullable String deploymentId, List<String> decisionDefinitionIds) {
    }
}