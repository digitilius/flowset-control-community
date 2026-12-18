/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.decisiondefinition.impl;

import feign.Request;
import feign.RequestTemplate;
import feign.RetryableException;
import io.flowset.control.entity.decisiondefinition.DecisionDefinitionData;
import io.flowset.control.entity.filter.DecisionDefinitionFilter;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableDecisionDefinitionMapper;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableDecision;
import io.flowset.control.restsupport.flowable.FlowableDmnApiClient;
import io.flowset.control.service.decisiondefinition.DecisionDefinitionLoadContext;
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
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlowableDecisionDefinitionServiceImplTest {

    private final FlowableDmnApiClient api = mock(FlowableDmnApiClient.class);
    private final FlowableDmnClientFactory dmnClientFactory = mock(FlowableDmnClientFactory.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableDecisionDefinitionMapper mapper = mock(FlowableDecisionDefinitionMapper.class);
    private final List<ListCall> listCalls = new ArrayList<>();
    private FlowableDecisionDefinitionServiceImpl service;
    private Function<ListCall, FlowableDataResponse<FlowableDecision>> listResponder;

    @BeforeEach
    void setUp() {
        when(dmnClientFactory.createClient()).thenReturn(api);
        when(mapper.toDecisionDefinitionData(any())).thenAnswer(invocation -> {
            FlowableDecision source = invocation.getArgument(0);
            DecisionDefinitionData target = new DecisionDefinitionData();
            target.setId(source.getId());
            target.setDecisionDefinitionId(source.getId());
            target.setKey(source.getKey());
            target.setVersion(source.getVersion());
            target.setName(source.getName());
            return target;
        });

        listCalls.clear();
        listResponder = call -> page(List.of(), 0);
        when(api.listDecisions(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            ListCall call = listCall(invocation);
            listCalls.add(call);
            return ResponseEntity.ok(listResponder.apply(call));
        });

        service = new FlowableDecisionDefinitionServiceImpl(dmnClientFactory, tenantProvider, mapper);
    }

    @Test
    @DisplayName("Latest versions query uses latest=true with sorted paged loads")
    void givenLatestFilter_whenFindLatestVersions_thenLatestFlagAndSortSent() {
        listResponder = call -> page(decisions(3), 3);

        List<DecisionDefinitionData> result = service.findLatestVersions();

        assertThat(result).hasSize(3);
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.latest()).isTrue();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isEqualTo("version");
            assertThat(call.order()).isEqualTo("asc");
        });
    }

    @Test
    @DisplayName("Shared filters, tenant and paging are sent to the DMN API")
    void givenFilters_whenFindAll_thenQueryParametersPopulated() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        DecisionDefinitionFilter filter = new DecisionDefinitionFilter();
        filter.setKey("credit-check");
        filter.setKeyLike("cred");
        filter.setNameLike("Check");
        filter.setVersion(2);
        filter.setDeploymentId("dep-dmn-1");
        filter.setLatestVersionOnly(true);
        listResponder = call -> page(List.of(decision("credit-check:2:2", "credit-check", 2, "Credit check")), 1);

        List<DecisionDefinitionData> result = service.findAll(new DecisionDefinitionLoadContext()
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
            assertThat(call.key()).isEqualTo("credit-check");
            assertThat(call.keyLike()).isEqualTo("%cred%");
            assertThat(call.nameLike()).isEqualTo("%Check%");
            assertThat(call.version()).isEqualTo(2);
            assertThat(call.deploymentId()).isEqualTo("dep-dmn-1");
            assertThat(call.latest()).isTrue();
            assertThat(call.tenantId()).isEqualTo("tenant-a");
        });
    }

    @Test
    @DisplayName("idIn loads each decision by id and skips missing rows")
    void givenIdIn_whenFindAll_thenDirectGetsUsed() {
        FlowableDecision first = decision("a:1:1", "a", 1, "Matching");
        when(api.getDecision(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            return switch (id) {
                case "a:1:1" -> ResponseEntity.ok(first);
                case "missing" -> throw remoteNotFound();
                default -> throw new AssertionError("Unexpected id " + id);
            };
        });
        DecisionDefinitionFilter filter = new DecisionDefinitionFilter();
        filter.setIdIn(List.of("a:1:1", "missing"));
        filter.setNameLike("Matching");
        filter.setLatestVersionOnly(false);

        List<DecisionDefinitionData> result = service.findAll(new DecisionDefinitionLoadContext().setFilter(filter));

        assertThat(result).extracting(DecisionDefinitionData::getId).containsExactly("a:1:1");
        assertThat(listCalls).isEmpty();
    }

    @Test
    @DisplayName("DMN XML is read from resourcedata after tenant check")
    void givenDecision_whenGetDmnXml_thenResourceDataReturned() {
        String xml = "<definitions id=\"credit-check\"/>";
        FlowableDecision decision = decision("credit-check:1:abc", "credit-check", 1, "Credit");
        when(api.getDecision("credit-check:1:abc")).thenReturn(ResponseEntity.ok(decision));
        when(api.getDecisionResourceData("credit-check:1:abc"))
                .thenReturn(ResponseEntity.ok(xml.getBytes(StandardCharsets.UTF_8)));

        assertThat(service.getDmnXml("credit-check:1:abc")).isEqualTo(xml);
    }

    @Test
    @DisplayName("Missing decision XML returns null")
    void givenMissingDecision_whenGetDmnXml_thenNull() {
        when(api.getDecision("missing")).thenThrow(remoteNotFound());

        assertThat(service.getDmnXml("missing")).isNull();
    }

    @Test
    @DisplayName("Version tag filter is ignored without failing the query")
    void givenVersionTag_whenGetCount_thenStillUsesListEndpoint() {
        DecisionDefinitionFilter filter = new DecisionDefinitionFilter();
        filter.setVersionTag("tag-1");
        listResponder = call -> page(List.of(decision("d:1:1", "d", 1, "D")), 1);

        assertThat(service.getCount(filter)).isEqualTo(1);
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
                Request.create(Request.HttpMethod.GET, "http://localhost/dmn-api/dmn-repository/decisions",
                        java.util.Map.of(), null, StandardCharsets.UTF_8, new RequestTemplate()));
        when(api.listDecisions(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any())).thenThrow(connectionFailure);

        assertThatThrownBy(() -> service.findAll(new DecisionDefinitionLoadContext()))
                .isInstanceOf(EngineConnectionFailedException.class);
    }

    private static RemoteProcessEngineException remoteNotFound() {
        return new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a decision with id 'missing'.");
    }

    private static FlowableDataResponse<FlowableDecision> page(List<FlowableDecision> decisions, long total) {
        FlowableDataResponse<FlowableDecision> response = new FlowableDataResponse<>();
        response.setData(decisions);
        response.setTotal(total);
        response.setSize(decisions.size());
        return response;
    }

    private static List<FlowableDecision> decisions(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> decision("credit-check:" + index + ":" + index, "credit-check", index + 1,
                        "Credit"))
                .toList();
    }

    private static FlowableDecision decision(String id, String key, int version, String name) {
        FlowableDecision decision = new FlowableDecision();
        decision.setId(id);
        decision.setKey(key);
        decision.setVersion(version);
        decision.setName(name);
        decision.setTenantId("");
        return decision;
    }

    private static ListCall listCall(InvocationOnMock invocation) {
        return new ListCall(
                invocation.getArgument(15),
                invocation.getArgument(16),
                invocation.getArgument(17),
                invocation.getArgument(18),
                invocation.getArgument(0),
                invocation.getArgument(1),
                invocation.getArgument(3),
                invocation.getArgument(8),
                invocation.getArgument(10),
                invocation.getArgument(9),
                invocation.getArgument(12));
    }

    private record ListCall(Integer start, Integer size, String sort, String order, String key, String keyLike,
                            String nameLike, Integer version, String deploymentId, Boolean latest, String tenantId) {
    }
}