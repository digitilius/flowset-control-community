/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment.flowable;

import io.flowset.control.entity.deployment.DeploymentResourceType;
import io.flowset.control.exception.RemoteProcessEngineException;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Prepares CMMN XML for Flowable {@code POST /cmmn-repository/deployments} (strip leading noise, enforce CMMN 1.1).
 */
@Component("control_FlowableCmmnXmlPreprocessor")
public class FlowableCmmnXmlPreprocessor {

    public static final String CMMN_11_NAMESPACE = "http://www.omg.org/spec/CMMN/20151109/MODEL";

    public static final String CMMN_11_REQUIRED_MESSAGE =
            "Flowable supports CMMN 1.1 only. Use namespace " + CMMN_11_NAMESPACE + " in the CMMN file.";

    private static final Pattern CMMN_11_NAMESPACE_PATTERN = Pattern.compile(
            "xmlns(?::\\w+)?\\s*=\\s*[\"']" + Pattern.quote(CMMN_11_NAMESPACE) + "[\"']",
            Pattern.CASE_INSENSITIVE);

    protected final FlowableDmnXmlPreprocessor leadingNoiseStripper;

    public FlowableCmmnXmlPreprocessor(FlowableDmnXmlPreprocessor leadingNoiseStripper) {
        this.leadingNoiseStripper = leadingNoiseStripper;
    }

    /**
     * Strips BOM and leading XML declarations / comments, then verifies CMMN 1.1 namespace.
     */
    public byte[] prepareForDeploy(byte[] rawContent) {
        if (rawContent == null || rawContent.length == 0) {
            throw new RemoteProcessEngineException("CMMN file is empty");
        }
        String xml = new String(rawContent, StandardCharsets.UTF_8);
        String stripped = leadingNoiseStripper.stripLeadingXmlNoise(xml);
        if (!isCmmn11(stripped)) {
            throw new RemoteProcessEngineException(CMMN_11_REQUIRED_MESSAGE);
        }
        return stripped.getBytes(StandardCharsets.UTF_8);
    }

    public boolean isCmmn11(String xml) {
        return CMMN_11_NAMESPACE_PATTERN.matcher(xml).find();
    }

    public static boolean isCmmnFileName(@Nullable String resourceName) {
        return DeploymentResourceType.fromFileName(resourceName) == DeploymentResourceType.CMMN;
    }

}