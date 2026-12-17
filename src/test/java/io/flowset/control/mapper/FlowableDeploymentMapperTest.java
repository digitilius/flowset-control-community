/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.deployment.DeploymentData;
import io.flowset.control.restsupport.flowable.FlowableDeployment;
import io.jmix.core.Metadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableDeploymentMapperTest {

    private FlowableDeploymentMapper mapper;

    @BeforeEach
    void setUp() {
        Metadata metadata = mock(Metadata.class);
        when(metadata.create(DeploymentData.class)).thenAnswer(invocation -> new DeploymentData());
        mapper = new FlowableDeploymentMapperImpl();
        mapper.metadata = metadata;
    }

    @Test
    @DisplayName("All shared Flowable deployment fields are mapped")
    void givenFlowableDeployment_whenToDeploymentData_thenAllSharedFieldsMapped() {
        FlowableDeployment source = new FlowableDeployment();
        source.setId("deployment-1");
        source.setName("Invoice approval");
        source.setDeploymentTime("2010-10-13T14:54:26.750+0000");
        source.setCategory("finance");
        source.setUrl("http://localhost/process-api/repository/deployments/deployment-1");
        source.setTenantId("tenant-a");

        DeploymentData result = mapper.toDeploymentData(source);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("deployment-1");
        assertThat(result.getDeploymentId()).isEqualTo("deployment-1");
        assertThat(result.getName()).isEqualTo("Invoice approval");
        assertThat(result.getTenantId()).isEqualTo("tenant-a");
        assertThat(result.getDeploymentTime()).isEqualTo(
                OffsetDateTime.of(2010, 10, 13, 14, 54, 26, 750_000_000, ZoneOffset.UTC));
        assertThat(result.getSource()).isNull();
    }

    @Test
    @DisplayName("Positive offset deployment time is normalized to UTC with the same instant")
    void givenPositiveOffsetDeploymentTime_whenToDeploymentData_thenSameInstantAndSupported() {
        FlowableDeployment colonOffset = new FlowableDeployment();
        colonOffset.setId("d1");
        colonOffset.setDeploymentTime("2010-10-13T16:54:26.750+02:00");
        FlowableDeployment rfcOffset = new FlowableDeployment();
        rfcOffset.setId("d2");
        rfcOffset.setDeploymentTime("2010-10-13T14:54:26.750+0000");

        DeploymentData colonResult = mapper.toDeploymentData(colonOffset);
        DeploymentData rfcResult = mapper.toDeploymentData(rfcOffset);

        Instant expected = Instant.parse("2010-10-13T14:54:26.750Z");
        assertThat(colonResult.getDeploymentTime().toInstant()).isEqualTo(expected);
        assertThat(colonResult.getDeploymentTime().getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(rfcResult.getDeploymentTime().toInstant()).isEqualTo(expected);
        assertThat(rfcResult.getDeploymentTime().getOffset()).isEqualTo(ZoneOffset.UTC);
    }

    @Test
    @DisplayName("Null source maps to null")
    void givenNullSource_whenToDeploymentData_thenNullReturned() {
        assertThat(mapper.toDeploymentData(null)).isNull();
    }

    @Test
    @DisplayName("Missing deployment time and source become null")
    void givenMissingDeploymentTime_whenToDeploymentData_thenTimeAndSourceNull() {
        FlowableDeployment nullTime = new FlowableDeployment();
        nullTime.setId("d1");
        FlowableDeployment blankTime = new FlowableDeployment();
        blankTime.setId("d2");
        blankTime.setDeploymentTime("  ");

        assertThat(mapper.toDeploymentData(nullTime).getDeploymentTime()).isNull();
        assertThat(mapper.toDeploymentData(nullTime).getSource()).isNull();
        assertThat(mapper.toDeploymentData(blankTime).getDeploymentTime()).isNull();
    }

    @Test
    @DisplayName("Null and blank time strings parse to null")
    void givenNullTime_whenParseDeploymentTime_thenNullReturned() {
        assertThat(mapper.parseDeploymentTime(null)).isNull();
        assertThat(mapper.parseDeploymentTime("")).isNull();
    }
}
