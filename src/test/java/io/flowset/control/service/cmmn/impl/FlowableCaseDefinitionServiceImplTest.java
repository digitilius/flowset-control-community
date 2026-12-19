/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.cmmn.impl;

import feign.Request;
import feign.RequestTemplate;
import feign.RetryableException;
import io.flowset.control.entity.cmmn.CaseDefinitionData;
import io.flowset.control.entity.cmmn.CaseDefinitionFilter;
import io.flowset.control.entity.cmmn.CmmnDeploymentData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableCaseDefinitionMapper;
import io.flowset.control.restsupport.flowable.FlowableCaseDefinition;
import io.flowset.control.restsupport.flowable.FlowableCmmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableCmmnDeployment;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableHistoricCaseInstance;
import io.flowset.control.service.cmmn.CaseDefinitionLoadContext;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.jmix.core.Sort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.http.ResponseEntity;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableCaseDefinitionServiceImplTest {

    private final FlowableCmmnApiClient api = mock(FlowableCmmnApiClient.class);
    private final FlowableCmmnClientFactory cmmnClientFactory = mock(FlowableCmmnClientFactory.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableCaseDefinitionMapper mapper = mock(FlowableCaseDefinitionMapper.class);
    private final List<ListCall> listCalls = new ArrayList<>();
    private FlowableCaseDefinitionServiceImpl service;
    private Function<ListCall, FlowableDataResponse<FlowableCaseDefinition>> listResponder;

    @BeforeEach
    void setUp() {
        when(cmmnClientFactory.createClient()).thenReturn(api);
        when(mapper.toCaseDefinitionData(any())).thenAnswer(invocation -> {
            FlowableCaseDefinition source = invocation.getArgument(0);
            CaseDefinitionData target = new CaseDefinitionData();
            target.setId(source.getId());
            target.setCaseDefinitionId(source.getId());
            target.setKey(source.getKey());
            target.setVersion(source.getVersion());
            target.setName(source.getName());
            return target;
        });
        when(mapper.toCmmnDeploymentData(any())).thenAnswer(invocation -> {
            FlowableCmmnDeployment source = invocation.getArgument(0);
            CmmnDeploymentData target = new CmmnDeploymentData();
            target.setId(source.getId());
            target.setName(source.getName());
            target.setDeploymentTime(source.getDeploymentTime());
            return target;
        });

        listCalls.clear();
        listResponder = call -> page(List.of(), 0);
        when(api.listCaseDefinitions(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any())).thenAnswer(invocation -> {
            ListCall call = listCall(invocation);
            listCalls.add(call);
            return ResponseEntity.ok(listResponder.apply(call));
        });

        service = new FlowableCaseDefinitionServiceImpl(cmmnClientFactory, tenantProvider, mapper);
    }

    @Test
    @DisplayName("Latest versions query uses latest=true with sorted paged loads")
    void givenLatestFilter_whenFindLatestVersions_thenLatestFlagAndSortSent() {
        listResponder = call -> page(definitions(3), 3);

        List<CaseDefinitionData> result = service.findLatestVersions();

        assertThat(result).hasSize(3);
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.latest()).isTrue();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isEqualTo("version");
            assertThat(call.order()).isEqualTo("asc");
        });
    }

    @Test
    @DisplayName("Shared filters, tenant and paging are sent to the CMMN API")
    void givenFilters_whenFindAll_thenQueryParametersPopulated() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        CaseDefinitionFilter filter = new CaseDefinitionFilter();
        filter.setKey("loan-case");
        filter.setKeyLike("loan");
        filter.setNameLike("Loan");
        filter.setVersion(2);
        filter.setDeploymentId("dep-cmmn-1");
        filter.setLatestVersionOnly(true);
        listResponder = call -> page(List.of(definition("loan-case:2:2", "loan-case", 2, "Loan case")), 1);

        List<CaseDefinitionData> result = service.findAll(new CaseDefinitionLoadContext()
                .setFilter(filter)
                .setFirstResult(5)
                .setMaxResults(10)
                .setSort(Sort.by(Sort.Direction.DESC, "name")));

        assertThat(result).hasSize(1);
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isEqualTo(5);
            assertThat(call.size()).isEqualTo(10);
            assertThat(call.sort()).isEqualTo("name");
            assertThat(call.order()).isEqualTo("desc");
            assertThat(call.key()).isEqualTo("loan-case");
            assertThat(call.keyLike()).isEqualTo("%loan%");
            assertThat(call.nameLike()).isEqualTo("%Loan%");
            assertThat(call.version()).isEqualTo(2);
            assertThat(call.deploymentId()).isEqualTo("dep-cmmn-1");
            assertThat(call.latest()).isTrue();
            assertThat(call.tenantId()).isEqualTo("tenant-a");
        });
    }

    @Test
    @DisplayName("idIn loads each case definition by id and skips missing rows")
    void givenIdIn_whenFindAll_thenDirectGetsUsed() {
        FlowableCaseDefinition first = definition("a:1:1", "a", 1, "Matching");
        when(api.getCaseDefinition(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            return switch (id) {
                case "a:1:1" -> ResponseEntity.ok(first);
                case "missing" -> throw remoteNotFound();
                default -> throw new AssertionError("Unexpected id " + id);
            };
        });
        CaseDefinitionFilter filter = new CaseDefinitionFilter();
        filter.setIdIn(List.of("a:1:1", "missing"));
        filter.setNameLike("Matching");
        filter.setLatestVersionOnly(false);

        List<CaseDefinitionData> result = service.findAll(new CaseDefinitionLoadContext().setFilter(filter));

        assertThat(result).extracting(CaseDefinitionData::getId).containsExactly("a:1:1");
        assertThat(listCalls).isEmpty();
    }

    @Test
    @DisplayName("Versions by key disable latest and sort by version ascending")
    void givenKey_whenFindAllByKey_thenAllVersionsLoaded() {
        listResponder = call -> page(List.of(
                definition("k:1:1", "k", 1, "V1"),
                definition("k:2:2", "k", 2, "V2")), 2);

        List<CaseDefinitionData> result = service.findAllByKey("k");

        assertThat(result).hasSize(2);
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.key()).isEqualTo("k");
            assertThat(call.latest()).isNull();
            assertThat(call.sort()).isEqualTo("version");
            assertThat(call.order()).isEqualTo("asc");
        });
    }

    @Test
    @DisplayName("CMMN XML is read from resourcedata after tenant check")
    void givenCaseDefinition_whenGetCmmnXml_thenResourceDataReturned() {
        String xml = "<definitions id=\"loan-case\"/>";
        FlowableCaseDefinition definition = definition("loan-case:1:abc", "loan-case", 1, "Loan");
        when(api.getCaseDefinition("loan-case:1:abc")).thenReturn(ResponseEntity.ok(definition));
        when(api.getCaseDefinitionResourceData("loan-case:1:abc"))
                .thenReturn(ResponseEntity.ok(xml.getBytes(StandardCharsets.UTF_8)));

        assertThat(service.getCmmnXml("loan-case:1:abc")).isEqualTo(xml);
    }

    @Test
    @DisplayName("Missing case definition XML returns null")
    void givenMissingCaseDefinition_whenGetCmmnXml_thenNull() {
        when(api.getCaseDefinition("missing")).thenThrow(remoteNotFound());

        assertThat(service.getCmmnXml("missing")).isNull();
    }

    @Test
    @DisplayName("Diagram PNG is returned from image endpoint when present")
    void givenCaseDefinition_whenGetDiagramImage_thenPngReturned() {
        byte[] png = new byte[] {1, 2, 3};
        FlowableCaseDefinition definition = definition("loan-case:1:abc", "loan-case", 1, "Loan");
        when(api.getCaseDefinition("loan-case:1:abc")).thenReturn(ResponseEntity.ok(definition));
        when(api.getCaseDefinitionImage("loan-case:1:abc")).thenReturn(ResponseEntity.ok(png));

        assertThat(service.getDiagramImage("loan-case:1:abc")).isEqualTo(png);
    }

    @Test
    @DisplayName("Absent diagram image returns null")
    void givenNoDiagram_whenGetDiagramImage_thenNull() {
        FlowableCaseDefinition definition = definition("loan-case:1:abc", "loan-case", 1, "Loan");
        when(api.getCaseDefinition("loan-case:1:abc")).thenReturn(ResponseEntity.ok(definition));
        when(api.getCaseDefinitionImage("loan-case:1:abc")).thenThrow(remoteNotFound());

        assertThat(service.getDiagramImage("loan-case:1:abc")).isNull();
    }

    @Test
    @DisplayName("CMMN deployment metadata is mapped from repository API")
    void givenDeploymentId_whenGetCmmnDeployment_thenDeploymentReturned() {
        FlowableCmmnDeployment deployment = new FlowableCmmnDeployment();
        deployment.setId("dep-1");
        deployment.setName("cases");
        deployment.setDeploymentTime("2026-01-01T00:00:00.000+0000");
        when(api.getDeployment("dep-1")).thenReturn(ResponseEntity.ok(deployment));

        CmmnDeploymentData result = service.getCmmnDeployment("dep-1");

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("dep-1");
        assertThat(result.getName()).isEqualTo("cases");
    }

    @Test
    @DisplayName("Historic case instance total is used as instance count")
    void givenDefinition_whenGetCaseInstanceCount_thenHistoricTotalReturned() {
        FlowableCaseDefinition definition = definition("loan-case:1:abc", "loan-case", 1, "Loan");
        when(api.getCaseDefinition("loan-case:1:abc")).thenReturn(ResponseEntity.ok(definition));
        FlowableDataResponse<FlowableHistoricCaseInstance> historic = new FlowableDataResponse<>();
        historic.setTotal(42);
        historic.setData(List.of());
        when(api.listHistoricCaseInstances(
                isNull(), eq("loan-case:1:abc"), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), eq(0),
                eq(1), isNull(), isNull())).thenReturn(ResponseEntity.ok(historic));

        assertThat(service.getCaseInstanceCount("loan-case:1:abc")).isEqualTo(42);
    }

    @Test
    @DisplayName("Connection errors on list throw EngineConnectionFailedException")
    void givenConnectionError_whenFindAll_thenEngineConnectionFailedExceptionThrown() {
        RetryableException connectionFailure = new RetryableException(
                -1,
                "connection failed",
                Request.HttpMethod.GET,
                new ConnectException("connection failed"),
                0L,
                Request.create(Request.HttpMethod.GET, "http://localhost/cmmn-api/cmmn-repository/case-definitions",
                        java.util.Map.of(), null, StandardCharsets.UTF_8, new RequestTemplate()));
        when(api.listCaseDefinitions(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any())).thenThrow(connectionFailure);

        assertThatThrownBy(() -> service.findAll(new CaseDefinitionLoadContext()))
                .isInstanceOf(EngineConnectionFailedException.class);
    }

    private static RemoteProcessEngineException remoteNotFound() {
        return new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a case definition with id 'missing'.");
    }

    private static FlowableDataResponse<FlowableCaseDefinition> page(List<FlowableCaseDefinition> definitions,
                                                                     long total) {
        FlowableDataResponse<FlowableCaseDefinition> response = new FlowableDataResponse<>();
        response.setData(definitions);
        response.setTotal(total);
        response.setSize(definitions.size());
        return response;
    }

    private static List<FlowableCaseDefinition> definitions(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> definition("loan-case:" + index + ":" + index, "loan-case", index + 1, "Loan"))
                .toList();
    }

    private static FlowableCaseDefinition definition(String id, String key, int version, String name) {
        FlowableCaseDefinition definition = new FlowableCaseDefinition();
        definition.setId(id);
        definition.setKey(key);
        definition.setVersion(version);
        definition.setName(name);
        definition.setTenantId("");
        return definition;
    }

    private static ListCall listCall(InvocationOnMock invocation) {
        return new ListCall(
                invocation.getArgument(11),
                invocation.getArgument(12),
                invocation.getArgument(13),
                invocation.getArgument(14),
                invocation.getArgument(0),
                invocation.getArgument(1),
                invocation.getArgument(3),
                invocation.getArgument(6),
                invocation.getArgument(8),
                invocation.getArgument(7),
                invocation.getArgument(9));
    }

    private record ListCall(Integer start, Integer size, String sort, String order, String key, String keyLike,
                            String nameLike, Integer version, String deploymentId, Boolean latest, String tenantId) {
    }
}