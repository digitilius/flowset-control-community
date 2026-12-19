/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment.impl;

import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.EngineNotSelectedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableDeploymentMapper;
import io.flowset.control.mapper.FlowableDeploymentResourceMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableDeployment;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessDefinition;
import io.flowset.control.service.deployment.CreatedDeployment;
import io.flowset.control.service.deployment.DeploymentContext;
import io.flowset.control.service.deployment.DeploymentFileOutcome;
import io.flowset.control.service.deployment.DeploymentFileOutcome.DeploymentFileOutcomeKind;
import io.flowset.control.service.deployment.flowable.FlowableCmmnDeployService;
import io.flowset.control.service.deployment.flowable.FlowableCmmnDeployService.FlowableCmmnDeployResult;
import io.flowset.control.service.deployment.flowable.FlowableDmnDeployService;
import io.flowset.control.service.deployment.flowable.FlowableDmnDeployService.FlowableDmnDeployResult;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FlowableDeploymentServiceImplWriteTest {

    private final FlowableProcessApiClient api = mock(FlowableProcessApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableDeploymentMapper deploymentMapper = mock(FlowableDeploymentMapper.class);
    private final FlowableDeploymentResourceMapper resourceMapper = mock(FlowableDeploymentResourceMapper.class);
    private final FlowableDmnDeployService dmnDeployService = mock(FlowableDmnDeployService.class);
    private final FlowableCmmnDeployService cmmnDeployService = mock(FlowableCmmnDeployService.class);
    private final AtomicReference<FeignClientCreationContext<?>> capturedContext = new AtomicReference<>();
    private final List<DefinitionCall> definitionCalls = new ArrayList<>();

    private BpmEngine engine;
    private FlowableDeploymentServiceImpl service;
    private java.util.function.Function<DefinitionCall, FlowableDataResponse<FlowableProcessDefinition>>
            definitionResponder;

    @BeforeEach
    void setUp() {
        engine = mock(BpmEngine.class);
        when(engine.getBaseUrl()).thenReturn("http://localhost:8080/process-api");
        when(engineService.getSelectedEngine()).thenReturn(engine);
        when(authenticator.createLockAwareAuthInterceptor(engine)).thenReturn(template -> {
        });
        when(feignClientProvider.createClient(any())).thenAnswer(invocation -> {
            capturedContext.set(invocation.getArgument(0));
            return api;
        });
        when(deploymentMapper.parseDeploymentTime(any())).thenAnswer(invocation ->
                parseTime(invocation.getArgument(0)));

        definitionCalls.clear();
        definitionResponder = call -> page(List.of(), 0);
        when(api.listProcessDefinitions(any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            DefinitionCall call = definitionCall(invocation);
            definitionCalls.add(call);
            return ResponseEntity.ok(definitionResponder.apply(call));
        });
        when(api.createDeployment(any(), any(), any())).thenReturn(ResponseEntity.status(201)
                .body(deployment("dep-1", "Deployment", "2024-01-01T10:00:00Z", "tenant-a")));
        when(api.deleteDeployment(any(), any())).thenReturn(ResponseEntity.noContent().build());
        when(dmnDeployService.deploy(any(), any(), any()))
                .thenReturn(new FlowableDmnDeployResult("dmn-dep-1", List.of("decision-1")));
        when(cmmnDeployService.deploy(any(), any(), any()))
                .thenReturn(new FlowableCmmnDeployResult("cmmn-dep-1", List.of("case-def-1")));

        service = new FlowableDeploymentServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, deploymentMapper, resourceMapper, dmnDeployService,
                cmmnDeployService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"process.bpmn", "process.bpmn20.xml"})
    @DisplayName("Single BPMN resource is sent as-is and deployed definitions are returned")
    void givenSingleBpmnResource_whenCreateDeployment_thenResourceSentAsIsAndDefinitionsReturned(String resourceName)
            throws IOException {
        byte[] content = "<definitions id=\"invoice\"/>".getBytes(StandardCharsets.UTF_8);
        definitionResponder = call -> page(List.of(definition("pd-1"), definition("pd-2")), 2);

        CreatedDeployment result = service.createDeployment(new DeploymentContext()
                .withResource(resourceName, new ByteArrayInputStream(content))
                .withDeploymentName("Invoice"));

        CreateCall call = captureCreate();
        assertThat(call.file().getName()).isEqualTo("file");
        assertThat(call.file().getOriginalFilename()).isEqualTo(resourceName);
        assertThat(call.file().getContentType()).isEqualTo("application/octet-stream");
        assertThat(call.file().getBytes()).containsExactly(content);
        assertThat(call.deploymentName()).isEqualTo("Invoice");
        assertThat(call.tenantId()).isNull();

        assertThat(result.getId()).isEqualTo("dep-1");
        assertThat(result.getName()).isEqualTo("Deployment");
        assertThat(result.getDeploymentTime()).isEqualTo(Instant.parse("2024-01-01T10:00:00Z"));
        assertThat(result.getDeployedProcessDefinitions()).containsExactly("pd-1", "pd-2");
        assertThat(result.getDeployedDecisionDefinitions()).isEmpty();
        assertThat(result.getDeployedCaseDefinitions()).isEmpty();

        assertThat(definitionCalls).singleElement().satisfies(definitionCall -> {
            assertThat(definitionCall.start()).isZero();
            assertThat(definitionCall.size()).isEqualTo(500);
            assertThat(definitionCall.deploymentId()).isEqualTo("dep-1");
            assertThat(definitionCall.sort()).isNull();
            assertThat(definitionCall.order()).isNull();
            assertThat(definitionCall.key()).isNull();
            assertThat(definitionCall.keyLike()).isNull();
            assertThat(definitionCall.nameLike()).isNull();
            assertThat(definitionCall.version()).isNull();
            assertThat(definitionCall.suspended()).isNull();
            assertThat(definitionCall.latest()).isNull();
            assertThat(definitionCall.tenantId()).isNull();
        });
    }

    @Test
    @DisplayName("Multiple resources are packaged into one zip part preserving directory paths and content")
    void givenMultipleResources_whenCreateDeployment_thenSingleZipWithEntries() throws IOException {
        byte[] bpmn = "<definitions/>".getBytes(StandardCharsets.UTF_8);
        byte[] form = "{\"components\":[]}".getBytes(StandardCharsets.UTF_8);

        service.createDeployment(new DeploymentContext()
                .withResource("bpmn/main.bpmn", new ByteArrayInputStream(bpmn))
                .withResource("forms/f.form", new ByteArrayInputStream(form)));

        CreateCall call = captureCreate();
        assertThat(call.file().getOriginalFilename()).isEqualTo("main.zip");
        Map<String, byte[]> entries = unzip(call.file().getBytes());
        assertThat(entries).containsOnlyKeys("bpmn/main.bpmn", "forms/f.form");
        assertThat(entries.get("bpmn/main.bpmn")).containsExactly(bpmn);
        assertThat(entries.get("forms/f.form")).containsExactly(form);
    }

    @ParameterizedTest
    @CsvSource({
            "forms/invoice.form, invoice.zip",
            "diagram.png, diagram.zip"
    })
    @DisplayName("Single non-BPMN non-DMN non-CMMN resource is wrapped into a one-entry zip")
    void givenSingleNonBpmnResource_whenCreateDeployment_thenOneEntryZip(String resourceName, String archiveName)
            throws IOException {
        byte[] content = ("content of " + resourceName).getBytes(StandardCharsets.UTF_8);

        service.createDeployment(new DeploymentContext()
                .withResource(resourceName, new ByteArrayInputStream(content)));

        CreateCall call = captureCreate();
        assertThat(call.file().getOriginalFilename()).isEqualTo(archiveName);
        Map<String, byte[]> entries = unzip(call.file().getBytes());
        assertThat(entries).containsOnlyKeys(resourceName);
        assertThat(entries.get(resourceName)).containsExactly(content);
    }

    @Test
    @DisplayName("Single DMN resource uses DMN API once and does not call process deployment")
    void givenSingleDmnResource_whenCreateDeployment_thenDmnApiUsed() throws IOException {
        byte[] dmn = """
                <?xml version="1.0"?>
                <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="d1">
                  <decision id="dec1"><decisionTable id="t1"/></decision>
                </definitions>
                """.getBytes(StandardCharsets.UTF_8);

        CreatedDeployment result = service.createDeployment(new DeploymentContext()
                .withResource("rules.dmn", new ByteArrayInputStream(dmn)));

        verify(api, never()).createDeployment(any(), any(), any());
        verify(dmnDeployService).deploy(eq("rules.dmn"), any(), any());

        assertThat(result.getId()).isEqualTo("dmn-dep-1");
        assertThat(result.getDeployedDecisionDefinitions()).containsExactly("decision-1");
        assertThat(result.getDeployedProcessDefinitions()).isEmpty();
        assertThat(result.getFileOutcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.resourceName()).isEqualTo("rules.dmn");
            assertThat(outcome.kind()).isEqualTo(DeploymentFileOutcomeKind.DMN_DEPLOYMENT);
            assertThat(outcome.deploymentId()).isEqualTo("dmn-dep-1");
        });
    }

    @Test
    @DisplayName("Single CMMN resource uses CMMN API once and does not call process deployment")
    void givenSingleCmmnResource_whenCreateDeployment_thenCmmnApiUsed() throws IOException {
        byte[] cmmn = """
                <definitions xmlns="http://www.omg.org/spec/CMMN/20151109/MODEL" id="c1">
                  <case id="oneTaskCase"/>
                </definitions>
                """.getBytes(StandardCharsets.UTF_8);

        CreatedDeployment result = service.createDeployment(new DeploymentContext()
                .withResource("case.cmmn", new ByteArrayInputStream(cmmn)));

        verify(api, never()).createDeployment(any(), any(), any());
        verify(cmmnDeployService).deploy(eq("case.cmmn"), any(), any());

        assertThat(result.getId()).isEqualTo("cmmn-dep-1");
        assertThat(result.getDeployedCaseDefinitions()).containsExactly("case-def-1");
        assertThat(result.getDeployedProcessDefinitions()).isEmpty();
        assertThat(result.getDeployedDecisionDefinitions()).isEmpty();
        assertThat(result.getFileOutcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.resourceName()).isEqualTo("case.cmmn");
            assertThat(outcome.kind()).isEqualTo(DeploymentFileOutcomeKind.CMMN_DEPLOYMENT);
            assertThat(outcome.deploymentId()).isEqualTo("cmmn-dep-1");
        });
    }

    @Test
    @DisplayName("Mixed BPMN, DMN and CMMN resources trigger separate deployments on three APIs")
    void givenBpmnDmnAndCmmn_whenCreateDeployment_thenSplitAcrossThreeApis() throws IOException {
        byte[] bpmn = "<definitions/>".getBytes(StandardCharsets.UTF_8);
        byte[] dmn = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="d1">
                  <decision id="dec1"><decisionTable id="t1"/></decision>
                </definitions>
                """.getBytes(StandardCharsets.UTF_8);
        byte[] cmmn = """
                <definitions xmlns="http://www.omg.org/spec/CMMN/20151109/MODEL" id="c1">
                  <case id="oneTaskCase"/>
                </definitions>
                """.getBytes(StandardCharsets.UTF_8);
        definitionResponder = call -> page(List.of(definition("pd-mixed")), 1);

        CreatedDeployment result = service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", new ByteArrayInputStream(bpmn))
                .withResource("rules.dmn", new ByteArrayInputStream(dmn))
                .withResource("case.cmmn", new ByteArrayInputStream(cmmn)));

        verify(api).createDeployment(any(), any(), any());
        verify(dmnDeployService).deploy(eq("rules.dmn"), any(), any());
        verify(cmmnDeployService).deploy(eq("case.cmmn"), any(), any());

        assertThat(result.getId()).isEqualTo("dep-1");
        assertThat(result.getDeployedProcessDefinitions()).containsExactly("pd-mixed");
        assertThat(result.getDeployedDecisionDefinitions()).containsExactly("decision-1");
        assertThat(result.getDeployedCaseDefinitions()).containsExactly("case-def-1");
        assertThat(result.getFileOutcomes()).hasSize(3);
        assertThat(result.getFileOutcomes().stream().map(DeploymentFileOutcome::kind))
                .containsExactly(DeploymentFileOutcomeKind.PROCESS_DEPLOYMENT,
                        DeploymentFileOutcomeKind.DMN_DEPLOYMENT,
                        DeploymentFileOutcomeKind.CMMN_DEPLOYMENT);
    }

    @Test
    @DisplayName("Mixed BPMN and DMN resources trigger separate process and DMN deployments")
    void givenBpmnAndDmn_whenCreateDeployment_thenSplitDeployments() throws IOException {
        byte[] bpmn = "<definitions/>".getBytes(StandardCharsets.UTF_8);
        byte[] dmn = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="d1">
                  <decision id="dec1"><decisionTable id="t1"/></decision>
                </definitions>
                """.getBytes(StandardCharsets.UTF_8);
        definitionResponder = call -> page(List.of(definition("pd-mixed")), 1);

        CreatedDeployment result = service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", new ByteArrayInputStream(bpmn))
                .withResource("rules.dmn", new ByteArrayInputStream(dmn)));

        verify(api).createDeployment(any(), any(), any());
        verify(dmnDeployService).deploy(eq("rules.dmn"), any(), any());

        assertThat(result.getId()).isEqualTo("dep-1");
        assertThat(result.getDeployedProcessDefinitions()).containsExactly("pd-mixed");
        assertThat(result.getDeployedDecisionDefinitions()).containsExactly("decision-1");
        assertThat(result.getFileOutcomes()).hasSize(2);
        assertThat(result.getFileOutcomes().stream().map(DeploymentFileOutcome::kind))
                .containsExactly(DeploymentFileOutcomeKind.PROCESS_DEPLOYMENT, DeploymentFileOutcomeKind.DMN_DEPLOYMENT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"processes.zip", "archive.bar", "processes.ZIP"})
    @DisplayName("Single zip or bar resource is forwarded byte-identical without re-zipping")
    void givenSingleArchiveResource_whenCreateDeployment_thenForwardedAsIs(String resourceName) throws IOException {
        byte[] content = new byte[]{0, 1, 2, 65, 66, 67, (byte) 255};

        service.createDeployment(new DeploymentContext()
                .withResource(resourceName, new ByteArrayInputStream(content)));

        CreateCall call = captureCreate();
        assertThat(call.file().getOriginalFilename()).isEqualTo(resourceName);
        assertThat(call.file().getBytes()).containsExactly(content);
    }

    @Test
    @DisplayName("Deployment name and tenant are passed verbatim and tenant is read from the tenant provider")
    void givenNameAndTenant_whenCreateDeployment_thenPassedToClient() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");

        service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", stream("process"))
                .withDeploymentName("My Deployment"));

        CreateCall call = captureCreate();
        assertThat(call.deploymentName()).isEqualTo("My Deployment");
        assertThat(call.tenantId()).isEqualTo("tenant-a");
    }

    @Test
    @DisplayName("Blank deployment name and tenant id are sent as null")
    void givenBlankNameAndTenant_whenCreateDeployment_thenNullPassedToClient() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("   ");

        service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", stream("process"))
                .withDeploymentName(" \t "));

        CreateCall call = captureCreate();
        assertThat(call.deploymentName()).isNull();
        assertThat(call.tenantId()).isNull();
    }

    @Test
    @DisplayName("skipUnchangedResources is ignored and the deployment is still created once")
    void givenSkipUnchangedResources_whenCreateDeployment_thenResourceStillDeployedOnce() throws IOException {
        service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", stream("process"))
                .withSkipUnchangedResources(true));

        ArgumentCaptor<MultipartFile> fileCaptor = ArgumentCaptor.forClass(MultipartFile.class);
        verify(api).createDeployment(fileCaptor.capture(), any(), any());
        assertThat(fileCaptor.getValue().getOriginalFilename()).isEqualTo("process.bpmn");
        assertThat(fileCaptor.getValue().getBytes()).containsExactly("process".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("Process definitions are loaded across pages of size 500 in order")
    void givenLargeDefinitionsResult_whenCreateDeployment_thenAllPagesLoadedInOrder() {
        definitionResponder = call -> {
            if (call.start() == 0) {
                return page(definitions(500, 0), 501);
            }
            if (call.start() == 500) {
                return page(List.of(definition("pd-500")), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        CreatedDeployment result = service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", stream("process")));

        assertThat(result.getDeployedProcessDefinitions()).hasSize(501);
        assertThat(result.getDeployedProcessDefinitions().getFirst()).isEqualTo("pd-0");
        assertThat(result.getDeployedProcessDefinitions().get(500)).isEqualTo("pd-500");
        assertThat(definitionCalls).hasSize(2);
        assertThat(definitionCalls.get(0).start()).isZero();
        assertThat(definitionCalls.get(1).start()).isEqualTo(500);
        assertThat(definitionCalls).allSatisfy(call -> {
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.deploymentId()).isEqualTo("dep-1");
        });
    }

    @Test
    @DisplayName("Null definitions response body and null page data yield an empty definition list")
    void givenNullDefinitionsResponses_whenLoadDefinitions_thenEmptyListReturned() {
        FlowableDataResponse<FlowableProcessDefinition> nullData = page(List.of(), 0);
        nullData.setData(null);

        when(api.listProcessDefinitions(any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any()))
                .thenReturn(null)
                .thenReturn(ResponseEntity.ok((FlowableDataResponse<FlowableProcessDefinition>) null))
                .thenReturn(ResponseEntity.ok(nullData));

        assertThat(service.loadDeployedProcessDefinitionIds(api, "dep-1")).isEmpty();
        assertThat(service.loadDeployedProcessDefinitionIds(api, "dep-1")).isEmpty();
        assertThat(service.loadDeployedProcessDefinitionIds(api, "dep-1")).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("definitionLookupFailures")
    @DisplayName("A definitions lookup failure after a successful deploy is tolerated")
    void givenDefinitionsLookupFailure_whenCreateDeployment_thenDeploymentResultStillReturned(RuntimeException failure) {
        when(api.listProcessDefinitions(any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any())).thenThrow(failure);

        CreatedDeployment result = service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", stream("process")));

        assertThat(result.getId()).isEqualTo("dep-1");
        assertThat(result.getName()).isEqualTo("Deployment");
        assertThat(result.getDeploymentTime()).isEqualTo(Instant.parse("2024-01-01T10:00:00Z"));
        assertThat(result.getDeployedProcessDefinitions()).isEmpty();
        assertThat(result.getDeployedDecisionDefinitions()).isEmpty();
        assertThat(result.getDeployedCaseDefinitions()).isEmpty();
    }

    static Stream<Arguments> definitionLookupFailures() {
        return Stream.of(
                Arguments.of(new IllegalStateException("lookup failed")),
                Arguments.of(new RuntimeException(new ConnectException("Connection refused"))),
                Arguments.of(new RemoteProcessEngineException("lookup failed")));
    }

    @ParameterizedTest
    @CsvSource({
            "2024-01-01T10:00:00Z, 2024-01-01T10:00:00Z",
            "2024-01-01T10:00:00.000+0000, 2024-01-01T10:00:00Z"
    })
    @DisplayName("Flowable deployment time strings are converted to Instant")
    void givenFlowableDeploymentTime_whenCreateDeployment_thenInstantParsed(String deploymentTime,
                                                                             String expectedInstant) {
        when(api.createDeployment(any(), any(), any())).thenReturn(ResponseEntity.status(201)
                .body(deployment("dep-1", "Deployment", deploymentTime, null)));

        CreatedDeployment result = service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", stream("process")));

        assertThat(result.getDeploymentTime()).isEqualTo(Instant.parse(expectedInstant));
    }

    @Test
    @DisplayName("Blank deployment time maps to null")
    void givenBlankDeploymentTime_whenCreateDeployment_thenNullInstant() {
        when(api.createDeployment(any(), any(), any())).thenReturn(ResponseEntity.status(201)
                .body(deployment("dep-1", "Deployment", "  ", null)));

        CreatedDeployment result = service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", stream("process")));

        assertThat(result.getDeploymentTime()).isNull();
    }

    @Test
    @DisplayName("Null deployment response body returns an empty result without definitions lookup")
    void givenNullDeploymentResponseBody_whenCreateDeployment_thenEmptyResultReturned() {
        when(api.createDeployment(any(), any(), any()))
                .thenReturn(ResponseEntity.status(201).build())
                .thenReturn(null);

        CreatedDeployment first = service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", stream("process")));
        CreatedDeployment second = service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", stream("process")));

        for (CreatedDeployment result : List.of(first, second)) {
            assertThat(result.getId()).isNull();
            assertThat(result.getName()).isNull();
            assertThat(result.getDeploymentTime()).isNull();
            assertThat(result.getDeployedProcessDefinitions()).isEmpty();
            assertThat(result.getDeployedDecisionDefinitions()).isEmpty();
            assertThat(result.getDeployedCaseDefinitions()).isEmpty();
        }
        assertThat(definitionCalls).isEmpty();
    }

    @Test
    @DisplayName("Empty resource map fails fast with IllegalArgumentException before HTTP")
    void givenEmptyResources_whenCreateDeployment_thenIllegalArgumentExceptionAndNoHttp() {
        assertThatThrownBy(() -> service.createDeployment(new DeploymentContext()))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(api);
        verify(engineService, never()).getSelectedEngine();
    }

    @Test
    @DisplayName("Connection failure on POST maps to EngineConnectionFailedException")
    void givenConnectionError_whenCreateDeployment_thenEngineConnectionFailedException() {
        RuntimeException connectionFailure = new RuntimeException(new ConnectException("Connection refused"));
        when(api.createDeployment(any(), any(), any())).thenThrow(connectionFailure);

        assertThatThrownBy(() -> service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", stream("process"))))
                .isInstanceOf(EngineConnectionFailedException.class)
                .hasMessage(connectionFailure.getMessage())
                .satisfies(exception -> assertThat(((EngineConnectionFailedException) exception).getStatusCode())
                        .isEqualTo(1));
    }

    @Test
    @DisplayName("RemoteProcessEngineException from POST propagates unchanged")
    void givenRemoteFailure_whenCreateDeployment_thenExceptionPropagatedUnchanged() {
        RemoteProcessEngineException failure = new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad Request")
                .withResponseMessage("Unsupported file extension");
        when(api.createDeployment(any(), any(), any())).thenThrow(failure);

        assertThatThrownBy(() -> service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", stream("process"))))
                .isSameAs(failure);
    }

    @Test
    @DisplayName("No selected engine throws EngineNotSelectedException without HTTP")
    void givenNoSelectedEngine_whenCreateDeployment_thenEngineNotSelectedException() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThatThrownBy(() -> service.createDeployment(new DeploymentContext()
                .withResource("process.bpmn", stream("process"))))
                .isInstanceOf(EngineNotSelectedException.class);
        verifyNoInteractions(api);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Delete forwards cascade without a tenant preflight or extra request")
    void givenCascadeFlag_whenDeleteById_thenDeleteCalledWithCascade(boolean cascade) {
        service.deleteById("d1", cascade, false, false);

        ArgumentCaptor<Boolean> cascadeCaptor = ArgumentCaptor.forClass(Boolean.class);
        verify(api).deleteDeployment(eq("d1"), cascadeCaptor.capture());
        assertThat(cascadeCaptor.getValue()).isEqualTo(cascade);
        verify(api, never()).getDeployment(anyString());
        verify(api, never()).getDeploymentResources(anyString());
    }

    @Test
    @DisplayName("skipCustomListeners and skipIoMappings are ignored and the delete is still issued")
    void givenSkipFlags_whenDeleteById_thenDeleteStillIssued() {
        service.deleteById("d1", true, true, false);
        service.deleteById("d2", false, false, true);

        verify(api).deleteDeployment("d1", true);
        verify(api).deleteDeployment("d2", false);
        verify(api, never()).getDeployment(anyString());
    }

    @Test
    @DisplayName("DELETE 404 and other remote failures propagate unchanged")
    void givenRemoteFailures_whenDeleteById_thenPropagatedUnchanged() {
        RemoteProcessEngineException notFound = new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a deployment with id 'missing'.");
        RemoteProcessEngineException runningInstances = new RemoteProcessEngineException("Conflict")
                .withEngineExceptionType("Internal Server Error")
                .withResponseMessage("Cannot delete deployment: running process instances exist");
        when(api.deleteDeployment("missing", true)).thenThrow(notFound);
        when(api.deleteDeployment("busy", false)).thenThrow(runningInstances);

        assertThatThrownBy(() -> service.deleteById("missing", true, false, false))
                .isSameAs(notFound);
        assertThatThrownBy(() -> service.deleteById("busy", false, false, false))
                .isSameAs(runningInstances);
    }

    @Test
    @DisplayName("Connection failure on DELETE maps to EngineConnectionFailedException")
    void givenConnectionError_whenDeleteById_thenEngineConnectionFailedException() {
        RuntimeException connectionFailure = new RuntimeException(new ConnectException("Connection refused"));
        when(api.deleteDeployment("d1", true)).thenThrow(connectionFailure);

        assertThatThrownBy(() -> service.deleteById("d1", true, false, false))
                .isInstanceOf(EngineConnectionFailedException.class)
                .hasMessage(connectionFailure.getMessage())
                .satisfies(exception -> assertThat(((EngineConnectionFailedException) exception).getStatusCode())
                        .isEqualTo(1));
    }

    @Test
    @DisplayName("No selected engine throws EngineNotSelectedException on delete without HTTP")
    void givenNoSelectedEngine_whenDeleteById_thenEngineNotSelectedException() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThatThrownBy(() -> service.deleteById("d1", true, false, false))
                .isInstanceOf(EngineNotSelectedException.class);
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Null delete response is accepted")
    void givenNullDeleteResponse_whenDeleteById_thenNoException() {
        when(api.deleteDeployment("d1", true)).thenReturn(null);

        service.deleteById("d1", true, false, false);

        verify(api).deleteDeployment("d1", true);
    }

    private CreateCall captureCreate() {
        ArgumentCaptor<MultipartFile> fileCaptor = ArgumentCaptor.forClass(MultipartFile.class);
        ArgumentCaptor<String> nameCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> tenantCaptor = ArgumentCaptor.forClass(String.class);
        verify(api).createDeployment(fileCaptor.capture(), nameCaptor.capture(), tenantCaptor.capture());
        return new CreateCall(fileCaptor.getValue(), nameCaptor.getValue(), tenantCaptor.getValue());
    }

    private static InputStream stream(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    private static Map<String, byte[]> unzip(byte[] archive) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries.put(entry.getName(), zip.readAllBytes());
            }
        }
        return entries;
    }

    private static OffsetDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return OffsetDateTime.parse(value, FlowableDateFormats.OFFSET_DATE_TIME)
                .withOffsetSameInstant(ZoneOffset.UTC);
    }

    private static <T> FlowableDataResponse<T> page(List<T> rows, long total) {
        FlowableDataResponse<T> response = new FlowableDataResponse<>();
        response.setData(rows);
        response.setTotal(total);
        response.setSize(rows.size());
        return response;
    }

    private static List<FlowableProcessDefinition> definitions(int count, int offset) {
        return IntStream.range(0, count)
                .mapToObj(index -> definition("pd-" + (index + offset)))
                .toList();
    }

    private static FlowableProcessDefinition definition(String id) {
        FlowableProcessDefinition definition = new FlowableProcessDefinition();
        definition.setId(id);
        return definition;
    }

    private static FlowableDeployment deployment(String id, String name, String time, String tenantId) {
        FlowableDeployment deployment = new FlowableDeployment();
        deployment.setId(id);
        deployment.setName(name);
        deployment.setDeploymentTime(time);
        deployment.setTenantId(tenantId);
        return deployment;
    }

    private static DefinitionCall definitionCall(InvocationOnMock invocation) {
        return new DefinitionCall(invocation.getArgument(0), invocation.getArgument(1),
                invocation.getArgument(2), invocation.getArgument(3), invocation.getArgument(4),
                invocation.getArgument(5), invocation.getArgument(6), invocation.getArgument(7),
                invocation.getArgument(8), invocation.getArgument(9), invocation.getArgument(10),
                invocation.getArgument(11));
    }

    private record CreateCall(MultipartFile file, String deploymentName, String tenantId) {
    }

    private record DefinitionCall(Integer start, Integer size, String sort, String order, String key,
                                  String keyLike, String nameLike, Integer version, String deploymentId,
                                  Boolean suspended, Boolean latest, String tenantId) {
    }
}
