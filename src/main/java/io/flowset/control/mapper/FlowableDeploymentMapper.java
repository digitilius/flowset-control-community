/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.deployment.DeploymentData;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableDeployment;
import io.jmix.core.Metadata;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Mapper(componentModel = "spring")
public abstract class FlowableDeploymentMapper {

    @Autowired
    protected Metadata metadata;

    @Mapping(target = "id", source = "id")
    @Mapping(target = "deploymentId", source = "id")
    @Mapping(target = "source", ignore = true)
    @Mapping(target = "deploymentTime", expression = "java(parseDeploymentTime(source.getDeploymentTime()))")
    public abstract DeploymentData toDeploymentData(FlowableDeployment source);

    protected DeploymentData targetClassFactory() {
        return metadata.create(DeploymentData.class);
    }

    @Nullable
    public OffsetDateTime parseDeploymentTime(@Nullable String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        return OffsetDateTime.parse(value, FlowableDateFormats.OFFSET_DATE_TIME)
                .withOffsetSameInstant(ZoneOffset.UTC);
    }
}
