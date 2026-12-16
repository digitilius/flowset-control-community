/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.processdefinition.ProcessDefinitionData;
import io.flowset.control.restsupport.flowable.FlowableProcessDefinition;
import io.jmix.core.Metadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableProcessDefinitionMapperTest {

    private FlowableProcessDefinitionMapper mapper;

    @BeforeEach
    void setUp() {
        Metadata metadata = mock(Metadata.class);
        when(metadata.create(ProcessDefinitionData.class)).thenAnswer(invocation -> new ProcessDefinitionData());
        mapper = new FlowableProcessDefinitionMapperImpl();
        mapper.metadata = metadata;
    }

    @Test
    @DisplayName("All shared Flowable process definition fields are mapped")
    void givenFlowableDefinition_whenToProcessDefinitionData_thenAllSharedFieldsMapped() {
        FlowableProcessDefinition source = new FlowableProcessDefinition();
        source.setId("invoice:2:abc");
        source.setKey("invoice");
        source.setVersion(2);
        source.setName("Invoice approval");
        source.setDescription("Approves invoices");
        source.setTenantId("tenant-a");
        source.setDeploymentId("deployment-1");
        source.setCategory("finance");
        source.setSuspended(true);
        source.setResource("http://localhost/process-api/repository/deployments/d1/resources/invoice%20v2.bpmn?download=true#content");
        source.setDiagramResource("http://localhost/process-api/repository/deployments/d1/resources/invoice%20v2.png");
        source.setStartFormDefined(true);

        ProcessDefinitionData result = mapper.toProcessDefinitionData(source);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("invoice:2:abc");
        assertThat(result.getProcessDefinitionId()).isEqualTo("invoice:2:abc");
        assertThat(result.getKey()).isEqualTo("invoice");
        assertThat(result.getVersion()).isEqualTo(2);
        assertThat(result.getName()).isEqualTo("Invoice approval");
        assertThat(result.getDescription()).isEqualTo("Approves invoices");
        assertThat(result.getTenantId()).isEqualTo("tenant-a");
        assertThat(result.getDeploymentId()).isEqualTo("deployment-1");
        assertThat(result.getCategory()).isEqualTo("finance");
        assertThat(result.getSuspended()).isTrue();
        assertThat(result.getResourceName()).isEqualTo("invoice v2.bpmn");
        assertThat(result.getDiagramResourceName()).isEqualTo("invoice v2.png");
    }

    @Test
    @DisplayName("A literal plus in a resource name is preserved")
    void givenPlusInResourceName_whenResourceName_thenPlusPreserved() {
        assertThat(mapper.resourceName("http://localhost/resources/invoice+final.bpmn"))
                .isEqualTo("invoice+final.bpmn");
        assertThat(mapper.resourceName("http://localhost/resources/invoice%2Bfinal.bpmn"))
                .isEqualTo("invoice+final.bpmn");
    }

    @Test
    @DisplayName("A malformed percent sequence in a resource name is preserved")
    void givenStrayPercentInResourceName_whenResourceName_thenPercentPreservedWithoutException() {
        assertThat(mapper.resourceName("http://localhost/resources/100% complete.bpmn"))
                .isEqualTo("100% complete.bpmn");
        assertThat(mapper.resourceName("http://localhost/resources/invoice%2G.bpmn"))
                .isEqualTo("invoice%2G.bpmn");
    }

    @Test
    @DisplayName("Camunda-only fields stay null and resource names are null-safe")
    void givenMinimalFlowableDefinition_whenToProcessDefinitionData_thenUnsupportedAndMissingFieldsAreNull() {
        FlowableProcessDefinition source = new FlowableProcessDefinition();
        source.setId("invoice:1:abc");
        source.setStartFormDefined(true);

        ProcessDefinitionData result = mapper.toProcessDefinitionData(source);

        assertThat(result.getVersionTag()).isNull();
        assertThat(result.getHistoryTimeToLive()).isNull();
        assertThat(result.getStartableInTaskList()).isNull();
        assertThat(result.getResourceName()).isNull();
        assertThat(result.getDiagramResourceName()).isNull();
    }

    @Test
    @DisplayName("Null source maps to null")
    void givenNullSource_whenToProcessDefinitionData_thenNullReturned() {
        assertThat(mapper.toProcessDefinitionData(null)).isNull();
    }
}
