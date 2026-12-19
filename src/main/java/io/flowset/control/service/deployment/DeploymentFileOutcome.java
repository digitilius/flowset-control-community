/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment;

import org.jspecify.annotations.Nullable;

/**
 * Per-resource outcome of a Flowable deployment upload (process, DMN and CMMN APIs may be used in one request).
 */
public record DeploymentFileOutcome(
        String resourceName,
        DeploymentFileOutcomeKind kind,
        @Nullable String deploymentId,
        @Nullable String detailMessage
) {
    public enum DeploymentFileOutcomeKind {
        PROCESS_DEPLOYMENT,
        DMN_DEPLOYMENT,
        CMMN_DEPLOYMENT,
        SKIPPED
    }
}