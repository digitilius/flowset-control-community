/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment.flowable;

import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableDecision;
import io.flowset.control.restsupport.flowable.FlowableDmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableDmnDeployment;
import io.flowset.control.service.decisiondefinition.impl.FlowableDmnClientFactory;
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
class FlowableDmnDeployServiceTest {

    @Mock
    private FlowableDmnClientFactory dmnClientFactory;
    @Mock
    private FlowableDmnApiClient dmnApiClient;

    private FlowableDmnDeployService deployService;

    @BeforeEach
    void setUp() {
        FlowableDmnXmlPreprocessor preprocessor = new FlowableDmnXmlPreprocessor();
        deployService = new FlowableDmnDeployService(dmnClientFactory, preprocessor);
    }

    @Test
    @DisplayName("DMN deploy posts one multipart file and loads deployed decision ids")
    void givenValidDmn_whenDeploy_thenClientCalledAndDecisionsReturned() throws Exception {
        when(dmnClientFactory.createClient()).thenReturn(dmnApiClient);
        byte[] dmn = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="d1">
                  <decision id="dec1" name="Dec 1"><decisionTable id="t1"/></decision>
                </definitions>
                """.getBytes(StandardCharsets.UTF_8);

        FlowableDmnDeployment deployment = new FlowableDmnDeployment();
        deployment.setId("dep-77");
        when(dmnApiClient.createDeployment(any(MultipartFile.class), isNull()))
                .thenReturn(ResponseEntity.ok(deployment));

        FlowableDecision decision = new FlowableDecision();
        decision.setId("credit:1:abc");
        FlowableDataResponse<FlowableDecision> page = new FlowableDataResponse<>();
        page.setData(List.of(decision));
        page.setTotal(1);
        when(dmnApiClient.listDecisions(any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), eq("dep-77"), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(ResponseEntity.ok(page));

        FlowableDmnDeployService.FlowableDmnDeployResult result =
                deployService.deploy("credit.dmn", dmn, null);

        ArgumentCaptor<MultipartFile> fileCaptor = ArgumentCaptor.forClass(MultipartFile.class);
        verify(dmnApiClient).createDeployment(fileCaptor.capture(), isNull());
        assertThat(fileCaptor.getValue().getOriginalFilename()).isEqualTo("credit.dmn");
        assertThat(new String(fileCaptor.getValue().getBytes(), StandardCharsets.UTF_8))
                .contains(FlowableDmnXmlPreprocessor.DMN_13_NAMESPACE);

        assertThat(result.deploymentId()).isEqualTo("dep-77");
        assertThat(result.decisionDefinitionIds()).containsExactly("credit:1:abc");
    }

    @Test
    @DisplayName("Blank tenant id is passed as null to DMN API")
    void givenBlankTenant_whenDeploy_thenNullTenantSent() {
        when(dmnClientFactory.createClient()).thenReturn(dmnApiClient);
        byte[] dmn = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="d1"/>
                """.getBytes(StandardCharsets.UTF_8);
        FlowableDmnDeployment deployment = new FlowableDmnDeployment();
        deployment.setId("dep-1");
        when(dmnApiClient.createDeployment(any(), eq(null))).thenReturn(ResponseEntity.ok(deployment));
        when(dmnApiClient.listDecisions(any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(ResponseEntity.ok(new FlowableDataResponse<>()));

        deployService.deploy("x.dmn", dmn, "  ");

        verify(dmnApiClient).createDeployment(any(), eq(null));
    }

    @Test
    @DisplayName("DMN 1.1 file fails before HTTP with resource name in message")
    void givenDmn11_whenDeploy_thenFailsBeforeHttp() {
        byte[] dmn = """
                <definitions xmlns="http://www.omg.org/spec/DMN/20151101/dmn.xsd" id="d1"/>
                """.getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> deployService.deploy("old.dmn", dmn, null))
                .isInstanceOf(RemoteProcessEngineException.class)
                .satisfies(ex -> assertThat(((RemoteProcessEngineException) ex).getResponseMessage())
                        .contains("[old.dmn]"));
        verify(dmnApiClient, org.mockito.Mockito.never()).createDeployment(any(), any());
    }
}