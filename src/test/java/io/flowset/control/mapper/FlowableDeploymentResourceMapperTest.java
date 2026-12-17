/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.deployment.DeploymentResource;
import io.flowset.control.restsupport.flowable.FlowableDeploymentResource;
import io.jmix.core.Metadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableDeploymentResourceMapperTest {

    private FlowableDeploymentResourceMapper mapper;

    @BeforeEach
    void setUp() {
        Metadata metadata = mock(Metadata.class);
        when(metadata.create(DeploymentResource.class)).thenAnswer(invocation -> new DeploymentResource());
        mapper = new FlowableDeploymentResourceMapperImpl();
        mapper.metadata = metadata;
    }

    @Test
    @DisplayName("Resource name is used as id, resourceId and name and deployment id is applied")
    void givenResourceWithUrlStyleName_whenMap_thenIdResourceIdNameSetAndDeploymentIdApplied() {
        FlowableDeploymentResource source = new FlowableDeploymentResource();
        source.setId("diagrams/process.bpmn");
        source.setUrl("http://localhost/resources/diagrams/process.bpmn");
        source.setContentUrl("http://localhost/resourcedata/diagrams/process.bpmn");
        source.setMediaType("text/xml");
        source.setType("processDefinition");

        DeploymentResource result = mapper.toDeploymentResource(source, "deployment-1");

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("diagrams/process.bpmn");
        assertThat(result.getResourceId()).isEqualTo("diagrams/process.bpmn");
        assertThat(result.getName()).isEqualTo("diagrams/process.bpmn");
        assertThat(result.getDeploymentId()).isEqualTo("deployment-1");
    }

    @Test
    @DisplayName("Minimal resource and null source are mapped null-safely")
    void givenMinimalResource_whenMap_thenMissingFieldsNullSafe() {
        FlowableDeploymentResource source = new FlowableDeploymentResource();

        DeploymentResource result = mapper.toDeploymentResource(source, "deployment-1");

        assertThat(result).isNotNull();
        assertThat(result.getId()).isNull();
        assertThat(result.getResourceId()).isNull();
        assertThat(result.getName()).isNull();
        assertThat(result.getDeploymentId()).isEqualTo("deployment-1");
        assertThat(mapper.toDeploymentResource(null, "deployment-1")).isNull();
    }
}
