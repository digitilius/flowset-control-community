/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.processdefinition.ProcessDefinitionData;
import io.flowset.control.restsupport.flowable.FlowableProcessDefinition;
import io.jmix.core.Metadata;
import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.springframework.beans.factory.annotation.Autowired;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

@Mapper(componentModel = "spring")
public abstract class FlowableProcessDefinitionMapper {

    @Autowired
    protected Metadata metadata;

    @Mapping(target = "id", source = "id")
    @Mapping(target = "processDefinitionId", source = "id")
    @Mapping(target = "resourceName", expression = "java(resourceName(source.getResource()))")
    @Mapping(target = "diagramResourceName", expression = "java(resourceName(source.getDiagramResource()))")
    @Mapping(target = "versionTag", ignore = true)
    @Mapping(target = "historyTimeToLive", ignore = true)
    @Mapping(target = "startableInTaskList", ignore = true)
    public abstract ProcessDefinitionData toProcessDefinitionData(FlowableProcessDefinition source);

    protected ProcessDefinitionData targetClassFactory() {
        return metadata.create(ProcessDefinitionData.class);
    }

    /**
     * Extracts the decoded last path segment from a Flowable deployment-resource URL.
     */
    @Nullable
    public String resourceName(@Nullable String resourceUrl) {
        if (resourceUrl == null) {
            return null;
        }

        int queryIndex = resourceUrl.indexOf('?');
        int fragmentIndex = resourceUrl.indexOf('#');
        int endIndex = resourceUrl.length();
        if (queryIndex >= 0) {
            endIndex = queryIndex;
        }
        if (fragmentIndex >= 0) {
            endIndex = Math.min(endIndex, fragmentIndex);
        }

        String path = resourceUrl.substring(0, endIndex);
        String lastSegment = path.substring(path.lastIndexOf('/') + 1);
        return URLDecoder.decode(escapeLiteralCharacters(lastSegment), StandardCharsets.UTF_8);
    }

    /**
     * URLDecoder is form-oriented and therefore decodes '+' to a space and rejects malformed percent sequences.
     * Escape those literals first while leaving valid percent-escaped UTF-8 bytes for URLDecoder to decode.
     */
    private String escapeLiteralCharacters(String value) {
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character == '+') {
                result.append("%2B");
            } else if (character == '%') {
                if (i + 2 < value.length() && isHexDigit(value.charAt(i + 1)) && isHexDigit(value.charAt(i + 2))) {
                    result.append(character);
                } else {
                    result.append("%25");
                }
            } else {
                result.append(character);
            }
        }
        return result.toString();
    }

    protected static boolean isHexDigit(char character) {
        return character >= '0' && character <= '9'
                || character >= 'a' && character <= 'f'
                || character >= 'A' && character <= 'F';
    }
}
