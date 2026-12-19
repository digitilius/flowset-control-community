/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.mapper;

import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.flowset.control.restsupport.flowable.FlowableCaseInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricCaseInstance;
import io.jmix.core.Metadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableCaseInstanceMapperTest {

    private FlowableCaseInstanceMapper mapper;

    @BeforeEach
    void setUp() {
        Metadata metadata = mock(Metadata.class);
        when(metadata.create(CaseInstanceData.class)).thenAnswer(invocation -> new CaseInstanceData());
        mapper = new FlowableCaseInstanceMapperImpl();
        mapper.metadata = metadata;
    }

    @Test
    @DisplayName("Runtime case instance maps definition key and version from definition id")
    void givenRuntimeCaseWithoutKey_whenToCaseInstanceData_thenKeyAndVersionParsed() {
        FlowableCaseInstance source = new FlowableCaseInstance();
        source.setId("ci-1");
        source.setCaseDefinitionId("loan-case:2:generation");

        CaseInstanceData result = mapper.toCaseInstanceData(source);

        assertThat(result.getCaseDefinitionId()).isEqualTo("loan-case:2:generation");
        assertThat(result.getCaseDefinitionKey()).isEqualTo("loan-case");
        assertThat(result.getCaseDefinitionVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("Historic case instance maps definition key from definition id")
    void givenHistoricCase_whenToCaseInstanceData_thenKeyParsed() {
        FlowableHistoricCaseInstance source = new FlowableHistoricCaseInstance();
        source.setId("ci-h-1");
        source.setCaseDefinitionId("my:complex:key:3:uuid-part");

        CaseInstanceData result = mapper.toCaseInstanceData(source);

        assertThat(result.getCaseDefinitionKey()).isEqualTo("my:complex:key");
        assertThat(result.getCaseDefinitionVersion()).isEqualTo(3);
    }
}