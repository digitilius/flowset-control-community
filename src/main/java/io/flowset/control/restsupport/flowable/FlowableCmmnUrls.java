/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;

/**
 * Derives the Flowable CMMN REST base URL from the configured process API base URL.
 */
@Slf4j
public final class FlowableCmmnUrls {

    private static final String PROCESS_API_SUFFIX = "/process-api";
    private static final String SERVICE_SUFFIX = "/service";
    private static final String CMMN_API_SUFFIX = "/cmmn-api";

    private FlowableCmmnUrls() {
    }

    /**
     * Computes the CMMN API root next to the process API URL ({@code /process-api} → {@code /cmmn-api},
     * {@code /service} → {@code /cmmn-api} for flowable-rest WAR layouts).
     */
    @Nullable
    public static String cmmnBaseUrl(@Nullable String processBaseUrl) {
        if (StringUtils.isBlank(processBaseUrl)) {
            return null;
        }
        String normalized = StringUtils.stripEnd(processBaseUrl.trim(), "/");
        if (normalized.endsWith(PROCESS_API_SUFFIX)) {
            return normalized.substring(0, normalized.length() - PROCESS_API_SUFFIX.length()) + CMMN_API_SUFFIX;
        }
        if (normalized.endsWith(SERVICE_SUFFIX)) {
            return normalized.substring(0, normalized.length() - SERVICE_SUFFIX.length()) + CMMN_API_SUFFIX;
        }
        int lastSlash = normalized.lastIndexOf('/');
        String parent = lastSlash > 0 ? normalized.substring(0, lastSlash) : normalized;
        String derived = parent + CMMN_API_SUFFIX;
        log.warn("Process base URL '{}' does not end with {} or {}; assuming CMMN API at '{}'",
                processBaseUrl, PROCESS_API_SUFFIX, SERVICE_SUFFIX, derived);
        return derived;
    }
}