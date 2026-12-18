/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment.flowable;

import io.flowset.control.exception.RemoteProcessEngineException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Prepares DMN XML for Flowable {@code POST /dmn-repository/deployments} (strip leading noise, enforce DMN 1.3).
 */
@Component("control_FlowableDmnXmlPreprocessor")
public class FlowableDmnXmlPreprocessor {

    public static final String DMN_13_NAMESPACE = "https://www.omg.org/spec/DMN/20191111/MODEL/";

    public static final String DMN_13_REQUIRED_MESSAGE =
            "Flowable supports DMN 1.3 only. Use namespace " + DMN_13_NAMESPACE + " in the DMN file.";

    private static final Pattern DMN_13_NAMESPACE_PATTERN = Pattern.compile(
            "xmlns\\s*=\\s*[\"']" + Pattern.quote(DMN_13_NAMESPACE) + "[\"']",
            Pattern.CASE_INSENSITIVE);

    /**
     * Strips BOM and leading XML declarations / comments, then verifies DMN 1.3 namespace.
     */
    public byte[] prepareForDeploy(byte[] rawContent) {
        if (rawContent == null || rawContent.length == 0) {
            throw new RemoteProcessEngineException("DMN file is empty");
        }
        String xml = new String(rawContent, StandardCharsets.UTF_8);
        String stripped = stripLeadingXmlNoise(xml);
        if (!isDmn13(stripped)) {
            throw new RemoteProcessEngineException(DMN_13_REQUIRED_MESSAGE);
        }
        return stripped.getBytes(StandardCharsets.UTF_8);
    }

    public String stripLeadingXmlNoise(String xml) {
        String remainder = xml;
        if (remainder.startsWith("\uFEFF")) {
            remainder = remainder.substring(1);
        }
        remainder = StringUtils.stripStart(remainder, null);
        while (true) {
            if (remainder.startsWith("<?xml")) {
                int end = remainder.indexOf("?>");
                if (end < 0) {
                    throw new RemoteProcessEngineException("Invalid DMN XML: unclosed XML declaration");
                }
                remainder = StringUtils.stripStart(remainder.substring(end + 2), null);
                continue;
            }
            if (remainder.startsWith("<!--")) {
                int end = remainder.indexOf("-->");
                if (end < 0) {
                    throw new RemoteProcessEngineException("Invalid DMN XML: unclosed comment");
                }
                remainder = StringUtils.stripStart(remainder.substring(end + 3), null);
                continue;
            }
            break;
        }
        return remainder;
    }

    public boolean isDmn13(String xml) {
        return DMN_13_NAMESPACE_PATTERN.matcher(xml).find();
    }

    public static boolean isDmnFileName(String resourceName) {
        if (resourceName == null) {
            return false;
        }
        String normalized = resourceName.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String fileName = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        return fileName.toLowerCase().endsWith(".dmn");
    }
}