/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.processinstance.ProcessInstanceState;
import io.flowset.control.entity.processinstance.RuntimeProcessInstanceData;
import io.flowset.control.restsupport.flowable.FlowableProcessInstance;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FlowableProcessInstanceMapperTest {

    private FlowableProcessInstanceMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new FlowableProcessInstanceMapperImpl();
    }

    @Test
    @DisplayName("Runtime response fields are mapped and incidents stay false")
    void givenRuntimeResponse_whenMap_thenIdInstanceIdBusinessKeyDefinitionIdAndSuspendedMapped() {
        FlowableProcessInstance source = new FlowableProcessInstance();
        source.setId("instance-1");
        source.setBusinessKey("INV-42");
        source.setProcessDefinitionId("invoice:3:abc");
        source.setSuspended(false);

        RuntimeProcessInstanceData result = mapper.toRuntimeProcessInstanceData(source);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("instance-1");
        assertThat(result.getInstanceId()).isEqualTo("instance-1");
        assertThat(result.getBusinessKey()).isEqualTo("INV-42");
        assertThat(result.getProcessDefinitionId()).isEqualTo("invoice:3:abc");
        assertThat(result.getSuspended()).isFalse();
        assertThat(result.getHasIncidents()).isFalse();
        assertThat(result.getState()).isEqualTo(ProcessInstanceState.ACTIVE);
    }

    @Test
    @DisplayName("Null suspended flag maps to false")
    void givenRuntimeResponseWithNullSuspended_whenMap_thenSuspendedFalse() {
        FlowableProcessInstance source = new FlowableProcessInstance();
        source.setId("instance-1");
        source.setSuspended(null);

        RuntimeProcessInstanceData result = mapper.toRuntimeProcessInstanceData(source);

        assertThat(result.getSuspended()).isFalse();
        assertThat(result.getHasIncidents()).isFalse();
        assertThat(result.getState()).isEqualTo(ProcessInstanceState.ACTIVE);
    }

    @Test
    @DisplayName("Suspended response maps to SUSPENDED state")
    void givenRuntimeResponseWithSuspendedTrue_whenMap_thenStateSuspended() {
        FlowableProcessInstance source = new FlowableProcessInstance();
        source.setId("instance-1");
        source.setSuspended(true);

        RuntimeProcessInstanceData result = mapper.toRuntimeProcessInstanceData(source);

        assertThat(result.getSuspended()).isTrue();
        assertThat(result.getHasIncidents()).isFalse();
        assertThat(result.getState()).isEqualTo(ProcessInstanceState.SUSPENDED);
    }
}
