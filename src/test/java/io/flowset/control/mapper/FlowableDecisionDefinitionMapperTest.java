/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.decisiondefinition.DecisionDefinitionData;
import io.flowset.control.restsupport.flowable.FlowableDecision;
import io.jmix.core.Metadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableDecisionDefinitionMapperTest {

    private FlowableDecisionDefinitionMapper mapper;

    @BeforeEach
    void setUp() {
        Metadata metadata = mock(Metadata.class);
        when(metadata.create(DecisionDefinitionData.class)).thenAnswer(invocation -> new DecisionDefinitionData());
        mapper = new FlowableDecisionDefinitionMapperImpl();
        mapper.metadata = metadata;
    }

    @Test
    @DisplayName("Flowable decision JSON fields map to DecisionDefinitionData per phase 6 contract")
    void givenFlowableDecision_whenToDecisionDefinitionData_thenSharedFieldsMapped() {
        FlowableDecision source = new FlowableDecision();
        source.setId("credit-check:1:abc");
        source.setKey("credit-check");
        source.setVersion(1);
        source.setName("Credit check");
        source.setCategory("finance");
        source.setDeploymentId("dep-dmn-1");
        source.setResourceName("credit-check.dmn");
        source.setTenantId("");

        DecisionDefinitionData result = mapper.toDecisionDefinitionData(source);

        assertThat(result.getId()).isEqualTo("credit-check:1:abc");
        assertThat(result.getDecisionDefinitionId()).isEqualTo("credit-check:1:abc");
        assertThat(result.getKey()).isEqualTo("credit-check");
        assertThat(result.getVersion()).isEqualTo(1);
        assertThat(result.getName()).isEqualTo("Credit check");
        assertThat(result.getCategory()).isEqualTo("finance");
        assertThat(result.getDeploymentId()).isEqualTo("dep-dmn-1");
        assertThat(result.getResourceName()).isEqualTo("credit-check.dmn");
        assertThat(result.getTenantId()).isNull();
        assertThat(result.getVersionTag()).isNull();
        assertThat(result.getHistoryTimeToLive()).isNull();
        assertThat(result.getDecisionRequirementsDefinitionId()).isNull();
        assertThat(result.getDecisionRequirementsDefinitionKey()).isNull();
    }

    @Test
    @DisplayName("Non-blank tenant id is preserved")
    void givenTenant_whenToDecisionDefinitionData_thenTenantMapped() {
        FlowableDecision source = new FlowableDecision();
        source.setId("d:1:a");
        source.setTenantId("tenant-a");

        assertThat(mapper.toDecisionDefinitionData(source).getTenantId()).isEqualTo("tenant-a");
    }
}