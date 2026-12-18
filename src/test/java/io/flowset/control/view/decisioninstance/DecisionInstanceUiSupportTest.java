/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.decisioninstance;

import io.flowset.control.entity.engine.EngineType;
import io.flowset.control.service.engine.EngineService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DecisionInstanceUiSupportTest {

    @Mock
    protected EngineService engineService;

    protected DecisionInstanceUiSupport support;

    @BeforeEach
    void setUp() {
        support = new DecisionInstanceUiSupport(engineService);
    }

    @Test
    void camundaSupportsProcessAndEvaluationTimeFilters() {
        when(engineService.getSelectedEngineType()).thenReturn(EngineType.CAMUNDA_7);

        assertThat(support.supportsProcessDefinitionFilter()).isTrue();
        assertThat(support.supportsEvaluationTimeRangeFilter()).isTrue();
    }

    @Test
    void flowableSkipsCamundaOnlyFilters() {
        when(engineService.getSelectedEngineType()).thenReturn(EngineType.FLOWABLE);

        assertThat(support.supportsProcessDefinitionFilter()).isFalse();
        assertThat(support.supportsEvaluationTimeRangeFilter()).isFalse();
    }

    @Test
    void noEngineDefaultsToCamundaCompatibleFilters() {
        when(engineService.getSelectedEngineType()).thenReturn(null);

        assertThat(support.supportsProcessDefinitionFilter()).isTrue();
        assertThat(support.supportsEvaluationTimeRangeFilter()).isTrue();
    }
}