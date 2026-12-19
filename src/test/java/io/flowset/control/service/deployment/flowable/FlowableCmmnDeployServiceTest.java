/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment.flowable;

import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.restsupport.flowable.FlowableCaseDefinition;
import io.flowset.control.restsupport.flowable.FlowableCmmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableCmmnDeployment;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.service.cmmn.impl.FlowableCmmnClientFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FlowableCmmnDeployServiceTest {

    @Mock
    private FlowableCmmnClientFactory cmmnClientFactory;
    @Mock
    private FlowableCmmnApiClient cmmnApiClient;

    private FlowableCmmnDeployService deployService;

    @BeforeEach
    void setUp() {
        FlowableDmnXmlPreprocessor dmnPreprocessor = new FlowableDmnXmlPreprocessor();
        FlowableCmmnXmlPreprocessor preprocessor = new FlowableCmmnXmlPreprocessor(dmnPreprocessor);
        deployService = new FlowableCmmnDeployService(cmmnClientFactory, preprocessor);
    }

    @Test
    @DisplayName("CMMN deploy posts one multipart file and loads deployed case definition ids")
    void givenValidCmmn_whenDeploy_thenClientCalledAndCaseDefinitionsReturned() throws Exception {
        when(cmmnClientFactory.createClient()).thenReturn(cmmnApiClient);
        byte[] cmmn = """
                <definitions xmlns="http://www.omg.org/spec/CMMN/20151109/MODEL" id="c1">
                  <case id="oneTaskCase" name="One task"/>
                </definitions>
                """.getBytes(StandardCharsets.UTF_8);

        FlowableCmmnDeployment deployment = new FlowableCmmnDeployment();
        deployment.setId("cmmn-dep-42");
        when(cmmnApiClient.createDeployment(any(MultipartFile.class), isNull()))
                .thenReturn(ResponseEntity.ok(deployment));

        FlowableCaseDefinition caseDefinition = new FlowableCaseDefinition();
        caseDefinition.setId("oneTaskCase:1:xyz");
        FlowableDataResponse<FlowableCaseDefinition> page = new FlowableDataResponse<>();
        page.setData(List.of(caseDefinition));
        page.setTotal(1);
        when(cmmnApiClient.listCaseDefinitions(any(), any(), any(), any(), any(), any(), any(), any(),
                eq("cmmn-dep-42"), any(), any(), any(), any(), any(), any()))
                .thenReturn(ResponseEntity.ok(page));

        FlowableCmmnDeployService.FlowableCmmnDeployResult result =
                deployService.deploy("case.cmmn", cmmn, null);

        ArgumentCaptor<MultipartFile> fileCaptor = ArgumentCaptor.forClass(MultipartFile.class);
        verify(cmmnApiClient).createDeployment(fileCaptor.capture(), isNull());
        assertThat(fileCaptor.getValue().getOriginalFilename()).isEqualTo("case.cmmn");
        assertThat(new String(fileCaptor.getValue().getBytes(), StandardCharsets.UTF_8))
                .contains(FlowableCmmnXmlPreprocessor.CMMN_11_NAMESPACE);

        assertThat(result.deploymentId()).isEqualTo("cmmn-dep-42");
        assertThat(result.caseDefinitionIds()).containsExactly("oneTaskCase:1:xyz");
    }

    @Test
    @DisplayName("Invalid CMMN namespace is rejected before HTTP")
    void givenWrongNamespace_whenDeploy_thenRemoteException() {
        byte[] cmmn = """
                <definitions xmlns="http://example.com/cmmn"><case id="x"/></definitions>
                """.getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> deployService.deploy("bad.cmmn", cmmn, null))
                .isInstanceOf(RemoteProcessEngineException.class)
                .satisfies(ex -> assertThat(((RemoteProcessEngineException) ex).getResponseMessage())
                        .contains("[bad.cmmn]"));
        verify(cmmnApiClient, org.mockito.Mockito.never()).createDeployment(any(), any());
    }
}