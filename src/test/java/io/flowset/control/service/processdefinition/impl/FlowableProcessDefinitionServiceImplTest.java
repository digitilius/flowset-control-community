/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.processdefinition.impl;

import feign.FeignException;
import feign.RequestInterceptor;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.ProcessDefinitionFilter;
import io.flowset.control.entity.processdefinition.ProcessDefinitionData;
import io.flowset.control.entity.processdefinition.ProcessDefinitionState;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableProcessDefinitionMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.restsupport.flowable.FlowableProcessDefinition;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.flowset.control.service.processdefinition.ProcessDefinitionLoadContext;
import io.jmix.core.Sort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.http.ResponseEntity;

import java.net.ConnectException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FlowableProcessDefinitionServiceImplTest {

    private final FlowableProcessApiClient api = mock(FlowableProcessApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableProcessDefinitionMapper mapper = mock(FlowableProcessDefinitionMapper.class);
    private final RequestInterceptor lockAware = template -> {
    };
    private final AtomicReference<FeignClientCreationContext<?>> capturedContext = new AtomicReference<>();
    private final List<ListCall> listCalls = new ArrayList<>();

    private BpmEngine engine;
    private FlowableProcessDefinitionServiceImpl service;
    private Function<ListCall, FlowableDataResponse<FlowableProcessDefinition>> listResponder;

    @BeforeEach
    void setUp() {
        engine = mock(BpmEngine.class);
        when(engine.getBaseUrl()).thenReturn("http://localhost:8080/process-api");
        when(engineService.getSelectedEngine()).thenReturn(engine);
        when(authenticator.createLockAwareAuthInterceptor(engine)).thenReturn(lockAware);
        when(feignClientProvider.createClient(any())).thenAnswer(invocation -> {
            capturedContext.set(invocation.getArgument(0));
            return api;
        });
        when(mapper.toProcessDefinitionData(any())).thenAnswer(invocation -> {
            FlowableProcessDefinition source = invocation.getArgument(0);
            ProcessDefinitionData target = new ProcessDefinitionData();
            target.setId(source.getId());
            target.setProcessDefinitionId(source.getId());
            target.setKey(source.getKey());
            target.setVersion(source.getVersion());
            target.setName(source.getName());
            return target;
        });

        listCalls.clear();
        listResponder = call -> page(List.of(), 0);
        when(api.listProcessDefinitions(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any())).thenAnswer(invocation -> {
            ListCall call = listCall(invocation);
            listCalls.add(call);
            return ResponseEntity.ok(listResponder.apply(call));
        });

        service = new FlowableProcessDefinitionServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, mapper);
    }

    @Test
    @DisplayName("Selected engine client uses Flowable decoder and lock-aware authentication")
    void givenSelectedEngine_whenCreateClient_thenFlowableContextAndLockAwareAuthenticationUsed() {
        assertThat(service.getCount(null)).isZero();

        assertThat(capturedContext.get().getClientClass()).isEqualTo(FlowableProcessApiClient.class);
        assertThat(capturedContext.get().getUrl()).isEqualTo("http://localhost:8080/process-api");
        assertThat(capturedContext.get().getErrorDecoder()).isInstanceOf(FlowableFeignErrorDecoder.class);
        assertThat(capturedContext.get().getRequestInterceptor()).isSameAs(lockAware);
        assertThat(capturedContext.get().getConnectTimeout()).isNull();
        assertThat(capturedContext.get().getReadTimeout()).isNull();
    }

    @Test
    @DisplayName("Latest versions are loaded with latest=true and 500-row pages")
    void givenLatestVersionsOverMultiplePages_whenFindLatestVersions_thenAllRowsReturned() {
        listResponder = call -> {
            if (call.start() == 0) {
                return page(definitions(500), 501);
            }
            if (call.start() == 500) {
                return page(List.of(definition("id-500", "invoice", 501, "Invoice")), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        List<ProcessDefinitionData> result = service.findLatestVersions();

        assertThat(result).hasSize(501);
        assertThat(listCalls).hasSize(2);
        assertThat(listCalls).allSatisfy(call -> {
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.latest()).isTrue();
            assertThat(call.key()).isNull();
            assertThat(call.sort()).isEqualTo("version");
            assertThat(call.order()).isEqualTo("asc");
        });
        assertThat(listCalls.get(1).start()).isEqualTo(500);
    }

    @Test
    @DisplayName("All versions by key use exact key and ascending version sort")
    void givenKey_whenFindAllByKey_thenAllVersionsRequestedWithoutLatest() {
        listResponder = call -> page(List.of(
                definition("invoice:1:1", "invoice", 1, "Invoice"),
                definition("invoice:2:2", "invoice", 2, "Invoice")), 2);

        List<ProcessDefinitionData> result = service.findAllByKey("invoice");

        assertThat(result).extracting(ProcessDefinitionData::getVersion).containsExactly(1, 2);
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.key()).isEqualTo("invoice");
            assertThat(call.latest()).isNull();
            assertThat(call.sort()).isEqualTo("version");
            assertThat(call.order()).isEqualTo("asc");
            assertThat(call.size()).isEqualTo(500);
        });
    }

    @Test
    @DisplayName("Supported filters, tenant, explicit page and sort are sent to Flowable")
    void givenSharedFilters_whenFindAll_thenFlowableQueryParametersPopulated() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
        filter.setKey("invoice");
        filter.setKeyLike("inv");
        filter.setNameLike("Appro");
        filter.setVersion(2);
        filter.setDeploymentId("deployment-1");
        filter.setState(ProcessDefinitionState.ACTIVE);
        filter.setLatestVersionOnly(true);
        listResponder = call -> page(List.of(definition("invoice:2:2", "invoice", 2, "Approval")), 20);

        List<ProcessDefinitionData> result = service.findAll(new ProcessDefinitionLoadContext()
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
            assertThat(call.key()).isEqualTo("invoice");
            assertThat(call.keyLike()).isEqualTo("%inv%");
            assertThat(call.nameLike()).isEqualTo("%Appro%");
            assertThat(call.version()).isEqualTo(2);
            assertThat(call.deploymentId()).isEqualTo("deployment-1");
            assertThat(call.suspended()).isFalse();
            assertThat(call.latest()).isTrue();
            assertThat(call.tenantId()).isEqualTo("tenant-a");
        });
    }

    @Test
    @DisplayName("Blank filters are omitted and suspended state sends suspended=true")
    void givenBlankTextFilters_whenFindAll_thenOptionalParametersOmitted() {
        ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
        filter.setKey(" ");
        filter.setKeyLike("");
        filter.setNameLike("  ");
        filter.setDeploymentId("");
        filter.setState(ProcessDefinitionState.SUSPENDED);
        filter.setLatestVersionOnly(false);

        service.findAll(new ProcessDefinitionLoadContext().setFilter(filter).setFirstResult(0).setMaxResults(1));

        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.key()).isNull();
            assertThat(call.keyLike()).isNull();
            assertThat(call.nameLike()).isNull();
            assertThat(call.deploymentId()).isNull();
            assertThat(call.suspended()).isTrue();
            assertThat(call.latest()).isNull();
        });
    }

    @ParameterizedTest
    @MethodSource("partialPaging")
    @DisplayName("A single null paging value preserves unpaged Camunda behavior")
    void givenPartialPaging_whenFindAll_thenAllPagesLoaded(ProcessDefinitionLoadContext context) {
        listResponder = call -> page(List.of(definition("id-1", "invoice", 1, "Invoice")), 1);

        assertThat(service.findAll(context)).hasSize(1);
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
        });
    }

    static Stream<Arguments> partialPaging() {
        return Stream.of(
                Arguments.of(new ProcessDefinitionLoadContext().setFirstResult(2)),
                Arguments.of(new ProcessDefinitionLoadContext().setMaxResults(1)));
    }

    @Test
    @DisplayName("Only the first supported sort property is sent")
    void givenUnknownAndMultipleSorts_whenFindAll_thenFirstSupportedSortUsed() {
        service.findAll(new ProcessDefinitionLoadContext()
                .setFirstResult(0)
                .setMaxResults(5)
                .setSort(Sort.by(Sort.Direction.DESC, "unsupported", "key", "version")));

        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.sort()).isEqualTo("key");
            assertThat(call.order()).isEqualTo("desc");
        });
    }

    @Test
    @DisplayName("Count uses one-row page and response total without sort")
    void givenFilterAndLargeTotal_whenGetCount_thenMinimalPageAndTotalUsed() {
        ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
        filter.setKeyLike("inv");
        listResponder = call -> page(List.of(definition("id-1", "invoice", 1, "Invoice")), 37);

        assertThat(service.getCount(filter)).isEqualTo(37);
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(1);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
            assertThat(call.keyLike()).isEqualTo("%inv%");
            assertThat(call.latest()).isTrue();
        });
    }

    @Test
    @DisplayName("Null filter counts all versions")
    void givenNullFilter_whenGetCount_thenLatestParameterOmitted() {
        listResponder = call -> page(List.of(), 3);

        assertThat(service.getCount(null)).isEqualTo(3);
        assertThat(listCalls.getFirst().latest()).isNull();
    }

    @Test
    @DisplayName("Version tag is ignored without rejecting the query")
    void givenVersionTag_whenFindAll_thenFilterIgnoredAndResultsReturned() {
        ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
        filter.setVersionTag("v1");
        listResponder = call -> page(List.of(definition("id-1", "invoice", 1, "Invoice")), 1);

        assertThat(service.findAll(new ProcessDefinitionLoadContext().setFilter(filter)
                .setFirstResult(0).setMaxResults(1))).hasSize(1);
        assertThat(service.getCount(filter)).isEqualTo(1);
    }

    @Test
    @DisplayName("keyIn queries each key once then deduplicates, sorts and pages client-side")
    void givenKeyIn_whenFindAll_thenMergedDeduplicatedSortedAndPaged() {
        FlowableProcessDefinition a1 = definition("a:1:1", "a", 1, "A");
        FlowableProcessDefinition a2 = definition("a:2:2", "a", 2, "A");
        FlowableProcessDefinition b1 = definition("b:1:3", "b", 3, "B");
        listResponder = call -> switch (call.key()) {
            case "a" -> page(List.of(a1, a2, a1), 3);
            case "b" -> page(List.of(b1), 1);
            default -> throw new AssertionError("Unexpected key " + call.key());
        };
        ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
        filter.setKeyIn(List.of("a", "b", "a"));
        filter.setLatestVersionOnly(false);

        List<ProcessDefinitionData> result = service.findAll(new ProcessDefinitionLoadContext()
                .setFilter(filter)
                .setSort(Sort.by(Sort.Direction.DESC, "version"))
                .setFirstResult(0)
                .setMaxResults(2));

        assertThat(result).extracting(ProcessDefinitionData::getId).containsExactly("b:1:3", "a:2:2");
        assertThat(listCalls).hasSize(2);
        assertThat(listCalls).allSatisfy(call -> assertThat(call.size()).isEqualTo(500));
    }

    @Test
    @DisplayName("keyIn count returns the merged result size")
    void givenKeyIn_whenGetCount_thenEmulatedResultSizeReturned() {
        listResponder = call -> switch (call.key()) {
            case "a" -> page(List.of(definition("a:1:1", "a", 1, "A"),
                    definition("a:2:2", "a", 2, "A")), 2);
            case "b" -> page(List.of(definition("b:1:3", "b", 1, "B")), 1);
            default -> throw new AssertionError("Unexpected key " + call.key());
        };
        ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
        filter.setKeyIn(List.of("a", "b"));
        filter.setLatestVersionOnly(false);

        assertThat(service.getCount(filter)).isEqualTo(3);
        assertThat(listCalls).hasSize(2);
    }

    @Test
    @DisplayName("idIn fetches IDs directly, skips missing rows and applies remaining filters")
    void givenIdIn_whenFindAll_thenMissingSkippedAndFiltersAppliedClientSide() {
        FlowableProcessDefinition first = definition("a:1:1", "a", 1, "Matching process");
        first.setTenantId("tenant-a");
        FlowableProcessDefinition second = definition("b:1:2", "b", 1, "Other process");
        second.setTenantId("tenant-a");
        FlowableProcessDefinition otherTenant = definition("c:1:3", "c", 1, "Matching process");
        otherTenant.setTenantId("tenant-b");
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        when(api.getProcessDefinition(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            return switch (id) {
                case "a:1:1" -> ResponseEntity.ok(first);
                case "b:1:2" -> ResponseEntity.ok(second);
                case "c:1:3" -> ResponseEntity.ok(otherTenant);
                case "missing" -> throw remoteNotFound();
                default -> throw new AssertionError("Unexpected id " + id);
            };
        });
        ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
        filter.setIdIn(List.of("a:1:1", "missing", "b:1:2", "c:1:3", "a:1:1"));
        filter.setNameLike("Matching");
        filter.setLatestVersionOnly(false);

        List<ProcessDefinitionData> result = service.findAll(new ProcessDefinitionLoadContext().setFilter(filter));

        assertThat(result).extracting(ProcessDefinitionData::getId).containsExactly("a:1:1");
        assertThat(listCalls).isEmpty();
    }

    @Test
    @DisplayName("idIn count uses the filtered emulated result size")
    void givenIdIn_whenGetCount_thenFilteredDefinitionsCounted() {
        when(api.getProcessDefinition(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            return ResponseEntity.ok(definition(id, id, 1, id.equals("1") ? "Matching" : "Other"));
        });
        ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
        filter.setIdIn(List.of("1", "2"));
        filter.setNameLike("Matching");
        filter.setLatestVersionOnly(false);

        assertThat(service.getCount(filter)).isEqualTo(1);
        assertThat(listCalls).isEmpty();
    }

    @Test
    @DisplayName("idIn and keyIn are intersected")
    void givenIdInAndKeyIn_whenFindAll_thenIntersectionReturned() {
        FlowableProcessDefinition first = definition("1", "a", 1, "A");
        FlowableProcessDefinition second = definition("2", "b", 1, "B");
        FlowableProcessDefinition third = definition("3", "c", 1, "C");
        Map<String, FlowableProcessDefinition> byId = Map.of("1", first, "2", second, "3", third);
        when(api.getProcessDefinition(anyString())).thenAnswer(invocation ->
                ResponseEntity.ok(byId.get(invocation.getArgument(0))));
        listResponder = call -> switch (call.key()) {
            case "a" -> page(List.of(first), 1);
            case "b" -> page(List.of(), 0);
            default -> throw new AssertionError("Unexpected key " + call.key());
        };
        ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
        filter.setIdIn(List.of("1", "2", "3"));
        filter.setKeyIn(List.of("a", "b"));
        filter.setLatestVersionOnly(false);

        assertThat(service.findAll(new ProcessDefinitionLoadContext().setFilter(filter)))
                .extracting(ProcessDefinitionData::getId)
                .containsExactly("1");
    }

    @Test
    @DisplayName("idIn latest filtering is checked against engine latest rows, not only requested IDs")
    void givenOnlyOlderIdAndLatestFilter_whenFindAll_thenOlderIdExcluded() {
        FlowableProcessDefinition older = definition("invoice:1:1", "invoice", 1, "Invoice");
        FlowableProcessDefinition latest = definition("invoice:2:2", "invoice", 2, "Invoice");
        when(api.getProcessDefinition("invoice:1:1")).thenReturn(ResponseEntity.ok(older));
        listResponder = call -> page(List.of(latest), 1);
        ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
        filter.setIdIn(List.of("invoice:1:1"));
        filter.setLatestVersionOnly(true);

        assertThat(service.findAll(new ProcessDefinitionLoadContext().setFilter(filter))).isEmpty();
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.key()).isEqualTo("invoice");
            assertThat(call.latest()).isTrue();
        });
    }

    @Test
    @DisplayName("Client-side emulation applies first supported sort and paging after intersection")
    void givenEmulatedRows_whenFindAll_thenClientSortAndPagingApplied() {
        FlowableProcessDefinition first = definition("1", "a", 1, "Alpha");
        FlowableProcessDefinition second = definition("2", "a", 2, "Beta");
        FlowableProcessDefinition third = definition("3", "a", 3, "Gamma");
        when(api.getProcessDefinition(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            return ResponseEntity.ok(switch (id) {
                case "1" -> first;
                case "2" -> second;
                default -> third;
            });
        });
        ProcessDefinitionFilter filter = new ProcessDefinitionFilter();
        filter.setIdIn(List.of("1", "2", "3"));
        filter.setLatestVersionOnly(false);

        List<ProcessDefinitionData> result = service.findAll(new ProcessDefinitionLoadContext()
                .setFilter(filter)
                .setSort(Sort.by(Sort.Direction.ASC, "unsupported", "name"))
                .setFirstResult(1)
                .setMaxResults(1));

        assertThat(result).extracting(ProcessDefinitionData::getName).containsExactly("Beta");
    }

    @Test
    @DisplayName("Both Feign and decoded Flowable not-found errors map to null")
    void givenNotFoundErrors_whenGetById_thenNullReturned() {
        FeignException feignNotFound = mock(FeignException.class);
        when(feignNotFound.status()).thenReturn(404);
        when(api.getProcessDefinition("missing"))
                .thenThrow(remoteNotFound())
                .thenThrow(feignNotFound);

        assertThat(service.getById("missing")).isNull();
        assertThat(service.getById("missing")).isNull();
    }

    @Test
    @DisplayName("Unrelated remote engine errors are not treated as not-found")
    void givenRemoteBadRequest_whenGetById_thenExceptionPropagated() {
        RemoteProcessEngineException failure = new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad request")
                .withResponseMessage("Invalid query");
        when(api.getProcessDefinition("id")).thenThrow(failure);

        assertThatThrownBy(() -> service.getById("id")).isSameAs(failure);
    }

    @Test
    @DisplayName("BPMN XML is returned exactly after definition and tenant preflight")
    void givenVisibleDefinitionAndXml_whenGetBpmnXml_thenExactXmlReturned() {
        String xml = "<definitions>\n  <process id=\"invoice\"/>\n</definitions>";
        when(api.getProcessDefinition("invoice:1:abc"))
                .thenReturn(ResponseEntity.ok(definition("invoice:1:abc", "invoice", 1, "Invoice")));
        when(api.getProcessDefinitionResourceData("invoice:1:abc")).thenReturn(ResponseEntity.ok(xml));

        assertThat(service.getBpmnXml("invoice:1:abc")).isEqualTo(xml);
        verify(api).getProcessDefinitionResourceData("invoice:1:abc");
    }

    @Test
    @DisplayName("Missing or cross-tenant definition prevents the XML resource request")
    void givenMissingDefinition_whenGetBpmnXml_thenNullWithoutResourceRequest() {
        when(api.getProcessDefinition("missing")).thenThrow(remoteNotFound());

        assertThat(service.getBpmnXml("missing")).isNull();
        verify(api, never()).getProcessDefinitionResourceData(anyString());
    }

    @Test
    @DisplayName("Resource-data not-found maps to null")
    void givenResourceDataNotFound_whenGetBpmnXml_thenNullReturned() {
        when(api.getProcessDefinition("id")).thenReturn(ResponseEntity.ok(definition("id", "invoice", 1, "Invoice")));
        when(api.getProcessDefinitionResourceData("id")).thenThrow(remoteNotFound());

        assertThat(service.getBpmnXml("id")).isNull();
    }

    @Test
    @DisplayName("No selected engine follows the established empty-result policy")
    void givenNoSelectedEngine_whenRead_thenMethodSpecificEmptyPolicyApplied() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThat(service.findLatestVersions()).isEmpty();
        assertThat(service.findAllByKey("invoice")).isEmpty();
        assertThat(service.findAll(new ProcessDefinitionLoadContext())).isEmpty();
        assertThat(service.getCount(null)).isZero();
        assertThat(service.getById("id")).isNull();
        assertThat(service.getBpmnXml("id")).isNull();
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Connection errors follow the method-specific Camunda error policy")
    void givenConnectionFailures_whenRead_thenMethodSpecificErrorPolicyApplied() {
        RuntimeException connectionFailure = new RuntimeException(new ConnectException("Connection refused"));
        listResponder = call -> {
            throw connectionFailure;
        };

        assertThat(service.findLatestVersions()).isEmpty();
        assertThat(service.findAllByKey("invoice")).isEmpty();
        assertThatThrownBy(() -> service.findAll(new ProcessDefinitionLoadContext()))
                .isInstanceOf(EngineConnectionFailedException.class);
        assertThatThrownBy(() -> service.getCount(null)).isInstanceOf(EngineConnectionFailedException.class);

        when(api.getProcessDefinition("id")).thenThrow(connectionFailure);
        assertThatThrownBy(() -> service.getById("id")).isInstanceOf(EngineConnectionFailedException.class);
        assertThat(service.getBpmnXml("id")).isNull();
    }

    @Test
    @DisplayName("Null response body and null page data are handled safely")
    void givenNullBodiesOrNullPageData_whenRead_thenEmptySafeResults() {
        listResponder = call -> null;
        assertThat(service.findAll(new ProcessDefinitionLoadContext().setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getCount(null)).isZero();

        listResponder = call -> {
            FlowableDataResponse<FlowableProcessDefinition> response = page(List.of(), 0);
            response.setData(null);
            return response;
        };
        assertThat(service.findAll(new ProcessDefinitionLoadContext())).isEmpty();
    }

    @Test
    @DisplayName("All write methods fail fast until phase 4 without HTTP calls")
    void givenWriteMethod_whenInvoked_thenUnsupportedOperationAndNoHttp() {
        assertThatThrownBy(() -> service.activateById("id", true))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        assertThatThrownBy(() -> service.activateAllVersionsByKey("key", true))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        assertThatThrownBy(() -> service.suspendById("id", true))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        assertThatThrownBy(() -> service.suspendAllVersionsByKey("key", true))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        assertThatThrownBy(() -> service.deleteAllVersionsByKey("key", true))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        assertThatThrownBy(() -> service.deleteById("id", true))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        verifyNoInteractions(api);
    }

    private static RemoteProcessEngineException remoteNotFound() {
        return new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a process definition with id 'missing'.");
    }

    private static FlowableDataResponse<FlowableProcessDefinition> page(
            List<FlowableProcessDefinition> definitions,
            long total) {
        FlowableDataResponse<FlowableProcessDefinition> response = new FlowableDataResponse<>();
        response.setData(definitions);
        response.setTotal(total);
        response.setSize(definitions.size());
        return response;
    }

    private static List<FlowableProcessDefinition> definitions(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> definition("id-" + index, "invoice", index + 1, "Invoice"))
                .toList();
    }

    private static FlowableProcessDefinition definition(String id, String key, int version, String name) {
        FlowableProcessDefinition definition = new FlowableProcessDefinition();
        definition.setId(id);
        definition.setKey(key);
        definition.setVersion(version);
        definition.setName(name);
        definition.setSuspended(false);
        return definition;
    }

    private static ListCall listCall(InvocationOnMock invocation) {
        return new ListCall(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2),
                invocation.getArgument(3), invocation.getArgument(4), invocation.getArgument(5),
                invocation.getArgument(6), invocation.getArgument(7), invocation.getArgument(8),
                invocation.getArgument(9), invocation.getArgument(10), invocation.getArgument(11));
    }

    private record ListCall(Integer start, Integer size, String sort, String order, String key, String keyLike,
                            String nameLike, Integer version, String deploymentId, Boolean suspended, Boolean latest,
                            String tenantId) {
    }
}
