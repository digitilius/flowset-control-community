/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.deployment.DeploymentResource;
import io.flowset.control.restsupport.flowable.FlowableDeploymentResource;
import io.jmix.core.Metadata;
import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.springframework.beans.factory.annotation.Autowired;

@Mapper(componentModel = "spring")
public abstract class FlowableDeploymentResourceMapper {

    @Autowired
    protected Metadata metadata;

    @Nullable
    public DeploymentResource toDeploymentResource(@Nullable FlowableDeploymentResource resource,
                                                   @Nullable String deploymentId) {
        if (resource == null) {
            return null;
        }
        return mapResource(resource, deploymentId);
    }

    @Mapping(target = "id", source = "resource.id")
    @Mapping(target = "resourceId", source = "resource.id")
    @Mapping(target = "name", source = "resource.id")
    @Mapping(target = "deploymentId", source = "deploymentId")
    protected abstract DeploymentResource mapResource(FlowableDeploymentResource resource, String deploymentId);

    protected DeploymentResource targetClassFactory() {
        return metadata.create(DeploymentResource.class);
    }
}
