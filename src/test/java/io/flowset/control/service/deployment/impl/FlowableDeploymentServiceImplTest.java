/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment.impl;

import feign.FeignException;
import feign.RequestInterceptor;
import io.flowset.control.entity.deployment.DeploymentData;
import io.flowset.control.entity.deployment.DeploymentResource;
import io.flowset.control.entity.engine.BpmEngine;
import io.flowset.control.entity.filter.DeploymentFilter;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableDeploymentMapper;
import io.flowset.control.mapper.FlowableDeploymentResourceMapper;
import io.flowset.control.restsupport.FeignClientCreationContext;
import io.flowset.control.restsupport.FeignClientProvider;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableDateFormats;
import io.flowset.control.restsupport.flowable.FlowableDeployment;
import io.flowset.control.restsupport.flowable.FlowableDeploymentResource;
import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import io.flowset.control.restsupport.flowable.FlowableProcessApiClient;
import io.flowset.control.service.deployment.DeploymentContext;
import io.flowset.control.service.deployment.DeploymentLoadContext;
import io.flowset.control.service.engine.EngineService;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.flowset.control.service.engine.auth.EngineAuthenticator;
import io.jmix.core.Sort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;

import java.net.ConnectException;
import java.net.URI;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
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

class FlowableDeploymentServiceImplTest {

    private final FlowableProcessApiClient api = mock(FlowableProcessApiClient.class);
    private final EngineService engineService = mock(EngineService.class);
    private final FeignClientProvider feignClientProvider = mock(FeignClientProvider.class);
    private final EngineAuthenticator authenticator = mock(EngineAuthenticator.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableDeploymentMapper deploymentMapper = mock(FlowableDeploymentMapper.class);
    private final FlowableDeploymentResourceMapper resourceMapper = mock(FlowableDeploymentResourceMapper.class);
    private final RequestInterceptor lockAware = template -> {
    };
    private final AtomicReference<FeignClientCreationContext<?>> capturedContext = new AtomicReference<>();
    private final List<ListCall> listCalls = new ArrayList<>();

    private BpmEngine engine;
    private FlowableDeploymentServiceImpl service;
    private Function<ListCall, FlowableDataResponse<FlowableDeployment>> listResponder;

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
        when(deploymentMapper.parseDeploymentTime(any())).thenAnswer(invocation ->
                parseTime(invocation.getArgument(0)));
        when(deploymentMapper.toDeploymentData(any())).thenAnswer(invocation -> {
            FlowableDeployment source = invocation.getArgument(0);
            DeploymentData target = new DeploymentData();
            target.setId(source.getId());
            target.setDeploymentId(source.getId());
            target.setName(source.getName());
            target.setTenantId(source.getTenantId());
            target.setDeploymentTime(parseTime(source.getDeploymentTime()));
            return target;
        });
        when(resourceMapper.toDeploymentResource(any(), any())).thenAnswer(invocation -> {
            FlowableDeploymentResource source = invocation.getArgument(0);
            String deploymentId = invocation.getArgument(1);
            DeploymentResource target = new DeploymentResource();
            target.setId(source.getId());
            target.setResourceId(source.getId());
            target.setName(source.getId());
            target.setDeploymentId(deploymentId);
            return target;
        });

        listCalls.clear();
        listResponder = call -> page(List.of(), 0);
        when(api.listDeployments(any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            ListCall call = listCall(invocation);
            listCalls.add(call);
            return ResponseEntity.ok(listResponder.apply(call));
        });

        service = new FlowableDeploymentServiceImpl(engineService, feignClientProvider, authenticator,
                new FlowableFeignErrorDecoder(), tenantProvider, deploymentMapper, resourceMapper);
    }

    @Test
    @DisplayName("Selected engine client uses Flowable decoder and lock-aware authentication")
    void givenSelectedEngine_whenCreateClient_thenFlowableContextDecoderAndLockAwareAuthUsed() {
        assertThat(service.getCount(null)).isZero();

        assertThat(capturedContext.get().getClientClass()).isEqualTo(FlowableProcessApiClient.class);
        assertThat(capturedContext.get().getUrl()).isEqualTo("http://localhost:8080/process-api");
        assertThat(capturedContext.get().getErrorDecoder()).isInstanceOf(FlowableFeignErrorDecoder.class);
        assertThat(capturedContext.get().getRequestInterceptor()).isSameAs(lockAware);
        assertThat(capturedContext.get().getConnectTimeout()).isNull();
        assertThat(capturedContext.get().getReadTimeout()).isNull();
    }

    @Test
    @DisplayName("Supported filters, tenant, explicit page and sort are sent to Flowable")
    void givenSupportedFilterPagingAndSort_whenFindAll_thenQueryParametersPopulated() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        DeploymentFilter filter = new DeploymentFilter();
        filter.setNameLike("Approval");
        listResponder = call -> page(List.of(deployment("d1", "Approval", "2024-01-01T00:00:00.000+0000", "tenant-a")), 1);

        List<DeploymentData> result = service.findAll(new DeploymentLoadContext()
                .setFilter(filter)
                .setFirstResult(5)
                .setMaxResults(10)
                .setSort(Sort.by(Sort.Direction.DESC, "deploymentTime")));

        assertThat(result).extracting(DeploymentData::getId).containsExactly("d1");
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isEqualTo(5);
            assertThat(call.size()).isEqualTo(10);
            assertThat(call.sort()).isEqualTo("deployTime");
            assertThat(call.order()).isEqualTo("desc");
            assertThat(call.nameLike()).isEqualTo("%Approval%");
            assertThat(call.tenantId()).isEqualTo("tenant-a");
            assertThat(call.withoutTenantId()).isNull();
        });
    }

    @Test
    @DisplayName("Blank filters are omitted")
    void givenBlankFilterValues_whenFindAll_thenOptionalParamsOmitted() {
        DeploymentFilter filter = new DeploymentFilter();
        filter.setNameLike("  ");

        service.findAll(new DeploymentLoadContext().setFilter(filter).setFirstResult(0).setMaxResults(1));

        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.nameLike()).isNull();
            assertThat(call.tenantId()).isNull();
            assertThat(call.withoutTenantId()).isNull();
        });
    }

    @ParameterizedTest
    @MethodSource("partialPaging")
    @DisplayName("A single null paging value loads all pages with size 500")
    void givenSingleNullPagingValue_whenFindAll_thenAllPagesLoadedWithSize500(DeploymentLoadContext context) {
        listResponder = call -> {
            if (call.start() == 0) {
                return page(deployments(500), 501);
            }
            if (call.start() == 500) {
                return page(List.of(deployment("id-500", "Last", "2024-01-01T00:00:00.000+0000", null)), 501);
            }
            throw new AssertionError("Unexpected start " + call.start());
        };

        List<DeploymentData> result = service.findAll(context);

        assertThat(result).hasSize(501);
        assertThat(listCalls).hasSize(2);
        assertThat(listCalls).allSatisfy(call -> assertThat(call.size()).isEqualTo(500));
        assertThat(listCalls.get(1).start()).isEqualTo(500);
    }

    static Stream<Arguments> partialPaging() {
        return Stream.of(
                Arguments.of(new DeploymentLoadContext().setFirstResult(2)),
                Arguments.of(new DeploymentLoadContext().setMaxResults(1)));
    }

    @Test
    @DisplayName("Only the first supported sort property is sent")
    void givenMultipleOrUnsupportedSorts_whenFindAll_thenFirstSupportedMappedSortSent() {
        service.findAll(new DeploymentLoadContext()
                .setFirstResult(0)
                .setMaxResults(5)
                .setSort(Sort.by(Sort.Direction.DESC, "unsupported", "deploymentTime", "name")));
        service.findAll(new DeploymentLoadContext()
                .setFirstResult(0)
                .setMaxResults(5)
                .setSort(Sort.by(Sort.Direction.ASC, "unsupported")));

        assertThat(listCalls).hasSize(2);
        assertThat(listCalls.get(0).sort()).isEqualTo("deployTime");
        assertThat(listCalls.get(0).order()).isEqualTo("desc");
        assertThat(listCalls.get(1).sort()).isNull();
        assertThat(listCalls.get(1).order()).isNull();
    }

    @Test
    @DisplayName("Count uses one-row page and response total without sort")
    void givenFilter_whenGetCount_thenOneRowPageNoSortAndTotalReturned() {
        DeploymentFilter filter = new DeploymentFilter();
        filter.setNameLike("Approval");
        listResponder = call -> page(List.of(deployment("d1")), 37);

        assertThat(service.getCount(filter)).isEqualTo(37);
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(1);
            assertThat(call.sort()).isNull();
            assertThat(call.order()).isNull();
            assertThat(call.nameLike()).isEqualTo("%Approval%");
        });
    }

    @Test
    @DisplayName("Null filter counts all deployments")
    void givenNullFilter_whenGetCount_thenAllDeploymentsCounted() {
        listResponder = call -> page(List.of(), 3);

        assertThat(service.getCount(null)).isEqualTo(3);
        assertThat(listCalls.getFirst().nameLike()).isNull();
    }

    @Test
    @DisplayName("deploymentAfter is a strict exclusive bound and null times are excluded")
    void givenDeploymentAfterFilter_whenFindAllAndCount_thenClientSideStrictAfterApplied() {
        List<FlowableDeployment> rows = List.of(
                deployment("before", "Before", "2024-01-01T00:00:00.000+0000", null),
                deployment("equal", "Equal", "2024-01-02T00:00:00.000+0000", null),
                deployment("after", "After", "2024-01-03T00:00:00.000+0000", null),
                deployment("no-time", "No time", null, null));
        listResponder = call -> page(rows, rows.size());
        DeploymentFilter filter = new DeploymentFilter();
        filter.setDeploymentAfter(time("2024-01-02T00:00:00Z"));

        List<DeploymentData> result = service.findAll(new DeploymentLoadContext().setFilter(filter));

        assertThat(result).extracting(DeploymentData::getId).containsExactly("after");
        assertThat(service.getCount(filter)).isEqualTo(1);
        assertThat(listCalls).allSatisfy(call -> {
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isNull();
        });
    }

    @Test
    @DisplayName("deploymentBefore is a strict exclusive bound and null times are excluded")
    void givenDeploymentBeforeFilter_whenFindAllAndCount_thenClientSideStrictBeforeApplied() {
        List<FlowableDeployment> rows = List.of(
                deployment("before", "Before", "2024-01-01T00:00:00.000+0000", null),
                deployment("equal", "Equal", "2024-01-02T00:00:00.000+0000", null),
                deployment("after", "After", "2024-01-03T00:00:00.000+0000", null),
                deployment("no-time", "No time", null, null));
        listResponder = call -> page(rows, rows.size());
        DeploymentFilter filter = new DeploymentFilter();
        filter.setDeploymentBefore(time("2024-01-02T00:00:00Z"));

        List<DeploymentData> result = service.findAll(new DeploymentLoadContext().setFilter(filter));

        assertThat(result).extracting(DeploymentData::getId).containsExactly("before");
        assertThat(service.getCount(filter)).isEqualTo(1);
    }

    @Test
    @DisplayName("Emulated filtered rows are sorted and paged client-side")
    void givenDeploymentAfterAndBeforeWithSortAndPaging_whenFindAll_thenFilteredRowsSortedAndPagedClientSide() {
        List<FlowableDeployment> rows = List.of(
                deployment("3", "C", "2024-01-03T00:00:00.000+0000", null),
                deployment("1", "A", "2024-01-01T00:00:00.000+0000", null),
                deployment("2", "B", "2024-01-02T00:00:00.000+0000", null),
                deployment("outside", "Outside", "2024-02-01T00:00:00.000+0000", null));
        listResponder = call -> page(rows, rows.size());
        DeploymentFilter filter = new DeploymentFilter();
        filter.setDeploymentAfter(time("2024-01-01T00:00:00Z"));
        filter.setDeploymentBefore(time("2024-02-01T00:00:00Z"));

        List<DeploymentData> result = service.findAll(new DeploymentLoadContext()
                .setFilter(filter)
                .setSort(Sort.by(Sort.Direction.DESC, "deploymentTime"))
                .setFirstResult(1)
                .setMaxResults(1));

        assertThat(result).extracting(DeploymentData::getId).containsExactly("2");
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(500);
            assertThat(call.sort()).isNull();
        });
    }

    @Test
    @DisplayName("Emulated rows without a supported sort are ordered by id ascending")
    void givenEmulatedRowsWithoutSupportedSort_whenFindAll_thenSortedByIdAscending() {
        List<FlowableDeployment> rows = List.of(
                deployment("c", "C", "2024-01-03T00:00:00.000+0000", null),
                deployment("a", "A", "2024-01-01T00:00:00.000+0000", null),
                deployment("b", "B", "2024-01-02T00:00:00.000+0000", null));
        listResponder = call -> page(rows, rows.size());
        DeploymentFilter filter = new DeploymentFilter();
        filter.setDeploymentAfter(time("2023-12-31T00:00:00Z"));
        filter.setDeploymentBefore(time("2024-01-04T00:00:00Z"));

        List<DeploymentData> result = service.findAll(new DeploymentLoadContext()
                .setFilter(filter)
                .setSort(Sort.by(Sort.Direction.DESC, "unsupported")));

        assertThat(result).extracting(DeploymentData::getId).containsExactly("a", "b", "c");
    }

    @Test
    @DisplayName("deploymentId filter fetches a single deployment and applies remaining filters client-side")
    void givenDeploymentIdFilter_whenFindAllAndCount_thenSingleGetUsed() {
        FlowableDeployment deployment = deployment("d1", "Approval", "2024-01-03T00:00:00.000+0000", null);
        when(api.getDeployment("d1")).thenReturn(ResponseEntity.ok(deployment));
        DeploymentFilter filter = new DeploymentFilter();
        filter.setDeploymentId("d1");
        filter.setNameLike("Approv");
        filter.setDeploymentAfter(time("2024-01-01T00:00:00Z"));

        assertThat(service.findAll(new DeploymentLoadContext().setFilter(filter)))
                .extracting(DeploymentData::getId).containsExactly("d1");
        assertThat(service.getCount(filter)).isEqualTo(1);
        assertThat(listCalls).isEmpty();
    }

    @Test
    @DisplayName("deploymentId filter returns empty for missing or cross-tenant deployments and applies combined filters")
    void givenDeploymentIdFilter_whenFindAll_thenMissingCrossTenantAndMismatchSkipped() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        when(api.getDeployment("missing")).thenThrow(remoteNotFound());
        when(api.getDeployment("other-tenant"))
                .thenReturn(ResponseEntity.ok(deployment("other-tenant", "Approval", "2024-01-03T00:00:00.000+0000", "tenant-b")));
        DeploymentFilter missingFilter = new DeploymentFilter();
        missingFilter.setDeploymentId("missing");
        DeploymentFilter otherTenantFilter = new DeploymentFilter();
        otherTenantFilter.setDeploymentId("other-tenant");

        assertThat(service.findAll(new DeploymentLoadContext().setFilter(missingFilter))).isEmpty();
        assertThat(service.getCount(missingFilter)).isZero();
        assertThat(service.findAll(new DeploymentLoadContext().setFilter(otherTenantFilter))).isEmpty();
        assertThat(service.getCount(otherTenantFilter)).isZero();
        assertThat(listCalls).isEmpty();
    }

    @Test
    @DisplayName("Source filter is ignored with a warning and without failure")
    void givenSourceFilter_whenFindAllAndCount_thenIgnoredWithoutException() {
        DeploymentFilter filter = new DeploymentFilter();
        filter.setSource("Flowset Control");
        listResponder = call -> page(List.of(deployment("d1")), 1);

        assertThat(service.findAll(new DeploymentLoadContext().setFilter(filter)
                .setFirstResult(0).setMaxResults(1))).hasSize(1);
        assertThat(service.getCount(filter)).isEqualTo(1);
    }

    @Test
    @DisplayName("tenantIdIn filter is emulated client-side")
    void givenTenantIdInFilter_whenFindAllAndCount_thenEmulatedMembershipApplied() {
        List<FlowableDeployment> rows = List.of(
                deployment("a", "A", "2024-01-01T00:00:00.000+0000", "tenant-a"),
                deployment("b", "B", "2024-01-01T00:00:00.000+0000", "tenant-b"),
                deployment("c", "C", "2024-01-01T00:00:00.000+0000", "tenant-c"),
                deployment("none", "None", "2024-01-01T00:00:00.000+0000", null));
        listResponder = call -> page(rows, rows.size());
        DeploymentFilter filter = new DeploymentFilter();
        filter.setTenantIdIn(java.util.Arrays.asList("tenant-a", "tenant-c", null));

        List<DeploymentData> result = service.findAll(new DeploymentLoadContext().setFilter(filter));

        assertThat(result).extracting(DeploymentData::getId).containsExactlyInAnyOrder("a", "c", "none");
        assertThat(service.getCount(filter)).isEqualTo(3);
        assertThat(listCalls).allSatisfy(call -> {
            assertThat(call.tenantId()).isNull();
            assertThat(call.size()).isEqualTo(500);
        });
    }

    @Test
    @DisplayName("withoutTenantId=true is sent when no current tenant is selected")
    void givenWithoutTenantIdAndNoCurrentTenant_whenFindAll_thenWithoutTenantIdTrueSent() {
        DeploymentFilter filter = new DeploymentFilter();
        filter.setWithoutTenantId(true);
        listResponder = call -> page(List.of(deployment("d1")), 1);

        assertThat(service.findAll(new DeploymentLoadContext().setFilter(filter)
                .setFirstResult(0).setMaxResults(1))).hasSize(1);
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.tenantId()).isNull();
            assertThat(call.withoutTenantId()).isTrue();
        });
    }

    @Test
    @DisplayName("withoutTenantId=true under a current tenant returns empty without HTTP")
    void givenWithoutTenantIdAndCurrentTenant_whenFindAll_thenEmptyAndNoRequest() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        DeploymentFilter filter = new DeploymentFilter();
        filter.setWithoutTenantId(true);

        assertThat(service.findAll(new DeploymentLoadContext().setFilter(filter))).isEmpty();
        assertThat(service.getCount(filter)).isZero();
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Null response body and null page data are handled safely")
    void givenNullResponseBodyAndNullData_whenRead_thenEmptySafeResults() {
        listResponder = call -> null;
        assertThat(service.findAll(new DeploymentLoadContext().setFirstResult(0).setMaxResults(1))).isEmpty();
        assertThat(service.getCount(null)).isZero();

        listResponder = call -> {
            FlowableDataResponse<FlowableDeployment> response = page(List.of(), 0);
            response.setData(null);
            return response;
        };
        assertThat(service.findAll(new DeploymentLoadContext())).isEmpty();

        FlowableDeployment deployment = deployment("d1", "Deployment", null, null);
        when(api.getDeployment("d1")).thenReturn(ResponseEntity.ok(deployment));
        when(api.getDeploymentResources("d1")).thenReturn(ResponseEntity.ok().build());
        when(api.getDeploymentResourceData(any(URI.class))).thenReturn(ResponseEntity.ok().build());

        assertThat(service.getDeploymentResources("d1")).isEmpty();
        assertThat(service.getDeploymentResourceData("d1", "process.bpmn")).isNull();
    }

    @Test
    @DisplayName("Both Feign and decoded Flowable not-found errors map to null for findById")
    void givenNotFoundErrors_whenFindById_thenNullReturned() {
        FeignException feignNotFound = mock(FeignException.class);
        when(feignNotFound.status()).thenReturn(404);
        when(api.getDeployment("missing"))
                .thenThrow(remoteNotFound())
                .thenThrow(feignNotFound);

        assertThat(service.findById("missing")).isNull();
        assertThat(service.findById("missing")).isNull();
    }

    @Test
    @DisplayName("Cross-tenant deployment is hidden by findById")
    void givenCrossTenantDeployment_whenFindById_thenNullReturned() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        when(api.getDeployment("d1"))
                .thenReturn(ResponseEntity.ok(deployment("d1", "Deployment", null, "tenant-b")));

        assertThat(service.findById("d1")).isNull();
    }

    @Test
    @DisplayName("Existing deployment is mapped by findById")
    void givenExistingDeployment_whenFindById_thenMappedDataReturned() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        when(api.getDeployment("d1")).thenReturn(ResponseEntity.ok(
                deployment("d1", "Approval", "2024-01-01T12:00:00.000+0200", "tenant-a")));

        DeploymentData result = service.findById("d1");

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo("d1");
        assertThat(result.getDeploymentId()).isEqualTo("d1");
        assertThat(result.getName()).isEqualTo("Approval");
        assertThat(result.getTenantId()).isEqualTo("tenant-a");
        assertThat(result.getDeploymentTime()).isEqualTo(time("2024-01-01T10:00:00Z"));
    }

    @Test
    @DisplayName("Deployment resources are mapped after tenant preflight")
    void givenExistingDeploymentAndResources_whenGetDeploymentResources_thenMappedWithDeploymentId() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        when(api.getDeployment("d1"))
                .thenReturn(ResponseEntity.ok(deployment("d1", "Deployment", null, "tenant-a")));
        FlowableDeploymentResource resource = new FlowableDeploymentResource();
        resource.setId("diagrams/process.bpmn");
        when(api.getDeploymentResources("d1")).thenReturn(ResponseEntity.ok(List.of(resource)));

        List<DeploymentResource> result = service.getDeploymentResources("d1");

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().getId()).isEqualTo("diagrams/process.bpmn");
        assertThat(result.getFirst().getResourceId()).isEqualTo("diagrams/process.bpmn");
        assertThat(result.getFirst().getName()).isEqualTo("diagrams/process.bpmn");
        assertThat(result.getFirst().getDeploymentId()).isEqualTo("d1");
    }

    @Test
    @DisplayName("Missing or cross-tenant deployment returns empty resources without requesting resources")
    void givenMissingOrCrossTenantDeployment_whenGetDeploymentResources_thenNoResourcesCallAndEmptyList() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        when(api.getDeployment("missing")).thenThrow(remoteNotFound());
        FeignException feignNotFound = mock(FeignException.class);
        when(feignNotFound.status()).thenReturn(404);
        when(api.getDeployment("feign-missing")).thenThrow(feignNotFound);
        when(api.getDeployment("other-tenant"))
                .thenReturn(ResponseEntity.ok(deployment("other-tenant", "Deployment", null, "tenant-b")));

        assertThat(service.getDeploymentResources("missing")).isEmpty();
        assertThat(service.getDeploymentResources("feign-missing")).isEmpty();
        assertThat(service.getDeploymentResources("other-tenant")).isEmpty();
        verify(api, never()).getDeploymentResources(anyString());
    }

    @Test
    @DisplayName("Not-found from the resources endpoint returns an empty list")
    void givenNotFoundErrors_whenGetDeploymentResources_thenEmptyListReturned() {
        when(api.getDeployment("d1")).thenReturn(ResponseEntity.ok(deployment("d1")));
        when(api.getDeployment("d2")).thenReturn(ResponseEntity.ok(deployment("d2")));
        FeignException feignNotFound = mock(FeignException.class);
        when(feignNotFound.status()).thenReturn(404);
        when(api.getDeploymentResources("d1")).thenThrow(remoteNotFound());
        when(api.getDeploymentResources("d2")).thenThrow(feignNotFound);

        assertThat(service.getDeploymentResources("d1")).isEmpty();
        assertThat(service.getDeploymentResources("d2")).isEmpty();
    }

    @Test
    @DisplayName("Deployment resource data is returned as bytes after tenant preflight")
    void givenExistingDeploymentAndBytes_whenGetDeploymentResourceData_thenByteArrayResourceReturned() throws Exception {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        when(api.getDeployment("d1"))
                .thenReturn(ResponseEntity.ok(deployment("d1", "Deployment", null, "tenant-a")));
        byte[] bytes = new byte[]{1, 2, 3};
        when(api.getDeploymentResourceData(any(URI.class))).thenReturn(ResponseEntity.ok(bytes));

        Resource result = service.getDeploymentResourceData("d1", "diagrams/my process+final.bpmn");

        assertThat(result).isNotNull();
        assertThat(result.getContentAsByteArray()).containsExactly(bytes);
        ArgumentCaptor<URI> uriCaptor = ArgumentCaptor.forClass(URI.class);
        verify(api).getDeploymentResourceData(uriCaptor.capture());
        URI uri = uriCaptor.getValue();
        assertThat(uri.getRawPath()).isEqualTo(
                "/process-api/repository/deployments/d1/resourcedata/diagrams%2Fmy%20process%2Bfinal.bpmn");
        assertThat(uri.getRawPath()).doesNotContain("%252F", "%2520", "%252B");
        assertThat(uri.getRawPath().substring(uri.getRawPath().indexOf("/resourcedata/") + "/resourcedata/".length()))
                .doesNotContain("/");
    }

    @Test
    @DisplayName("Empty resource bytes are still returned as a resource")
    void givenEmptyBytes_whenGetDeploymentResourceData_thenEmptyResourceReturned() throws Exception {
        when(api.getDeployment("d1")).thenReturn(ResponseEntity.ok(deployment("d1")));
        when(api.getDeploymentResourceData(any(URI.class))).thenReturn(ResponseEntity.ok(new byte[0]));

        Resource result = service.getDeploymentResourceData("d1", "empty.bpmn");

        assertThat(result).isNotNull();
        assertThat(result.getContentAsByteArray()).isEmpty();
    }

    @Test
    @DisplayName("Missing or cross-tenant deployment returns null resource data without requesting data")
    void givenMissingOrCrossTenantDeployment_whenGetDeploymentResourceData_thenNullWithoutDataCall() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        when(api.getDeployment("missing")).thenThrow(remoteNotFound());
        when(api.getDeployment("other-tenant"))
                .thenReturn(ResponseEntity.ok(deployment("other-tenant", "Deployment", null, "tenant-b")));

        assertThat(service.getDeploymentResourceData("missing", "process.bpmn")).isNull();
        assertThat(service.getDeploymentResourceData("other-tenant", "process.bpmn")).isNull();
        verify(api, never()).getDeploymentResourceData(any(URI.class));
    }

    @Test
    @DisplayName("Not-found resource data returns null for both error forms")
    void givenResourceDataNotFound_whenGetDeploymentResourceData_thenNullReturned() {
        when(api.getDeployment("d1")).thenReturn(ResponseEntity.ok(deployment("d1")));
        FeignException feignNotFound = mock(FeignException.class);
        when(feignNotFound.status()).thenReturn(404);
        when(api.getDeploymentResourceData(any(URI.class)))
                .thenThrow(remoteNotFound())
                .thenThrow(feignNotFound);

        assertThat(service.getDeploymentResourceData("d1", "missing.bpmn")).isNull();
        assertThat(service.getDeploymentResourceData("d1", "missing.bpmn")).isNull();
    }

    @Test
    @DisplayName("Unrelated remote engine errors propagate unchanged")
    void givenRemoteBadRequest_whenRead_thenExceptionPropagatedNotTreatedAsNotFound() {
        RemoteProcessEngineException failure = new RemoteProcessEngineException("Bad request")
                .withEngineExceptionType("Bad request")
                .withResponseMessage("Invalid query");
        when(api.getDeployment("id")).thenThrow(failure);
        assertThatThrownBy(() -> service.findById("id")).isSameAs(failure);
        assertThatThrownBy(() -> service.getDeploymentResources("id")).isSameAs(failure);
        assertThatThrownBy(() -> service.getDeploymentResourceData("id", "process.bpmn")).isSameAs(failure);

        when(api.getDeployment("resource-deployment")).thenReturn(ResponseEntity.ok(deployment("resource-deployment")));
        when(api.getDeploymentResources("resource-deployment")).thenThrow(failure);
        when(api.getDeploymentResourceData(any(URI.class))).thenThrow(failure);
        assertThatThrownBy(() -> service.getDeploymentResources("resource-deployment")).isSameAs(failure);
        assertThatThrownBy(() -> service.getDeploymentResourceData("resource-deployment", "process.bpmn"))
                .isSameAs(failure);
    }

    @Test
    @DisplayName("No selected engine follows the established empty-result policy")
    void givenNoSelectedEngine_whenRead_thenMethodSpecificEmptyPolicyApplied() {
        when(engineService.getSelectedEngine()).thenReturn(null);

        assertThat(service.findAll(new DeploymentLoadContext())).isEmpty();
        assertThat(service.getCount(null)).isZero();
        assertThat(service.findById("id")).isNull();
        assertThat(service.getDeploymentResources("id")).isEmpty();
        assertThat(service.getDeploymentResourceData("id", "process.bpmn")).isNull();
        verifyNoInteractions(api);
    }

    @Test
    @DisplayName("Connection errors follow the method-specific error policy")
    void givenConnectionFailures_whenRead_thenMethodSpecificErrorPolicyApplied() {
        RuntimeException connectionFailure = new RuntimeException(new ConnectException("Connection refused"));
        listResponder = call -> {
            throw connectionFailure;
        };

        assertThatThrownBy(() -> service.findAll(new DeploymentLoadContext()))
                .isInstanceOf(EngineConnectionFailedException.class);
        assertThatThrownBy(() -> service.getCount(null))
                .isInstanceOf(EngineConnectionFailedException.class);

        when(api.getDeployment("id")).thenThrow(connectionFailure);
        assertThatThrownBy(() -> service.findById("id"))
                .isInstanceOf(EngineConnectionFailedException.class);
        assertThatThrownBy(() -> service.getDeploymentResources("id")).isSameAs(connectionFailure);
        assertThatThrownBy(() -> service.getDeploymentResourceData("id", "process.bpmn"))
                .isSameAs(connectionFailure);
    }

    @Test
    @DisplayName("Write methods fail fast until phase 4 without HTTP calls")
    void givenWriteMethods_whenInvoked_thenUnsupportedOperationAndNoHttp() {
        assertThatThrownBy(() -> service.createDeployment(mock(DeploymentContext.class)))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        assertThatThrownBy(() -> service.deleteById("id", true, true, true))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("phase 4");
        verifyNoInteractions(api);
    }

    private static OffsetDateTime time(String iso) {
        return OffsetDateTime.parse(iso).withOffsetSameInstant(ZoneOffset.UTC);
    }

    private static OffsetDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return OffsetDateTime.parse(value, FlowableDateFormats.OFFSET_DATE_TIME)
                .withOffsetSameInstant(ZoneOffset.UTC);
    }

    private static RemoteProcessEngineException remoteNotFound() {
        return new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find a deployment with id 'missing'.");
    }

    private static FlowableDataResponse<FlowableDeployment> page(List<FlowableDeployment> deployments, long total) {
        FlowableDataResponse<FlowableDeployment> response = new FlowableDataResponse<>();
        response.setData(deployments);
        response.setTotal(total);
        response.setSize(deployments.size());
        return response;
    }

    private static List<FlowableDeployment> deployments(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> deployment("id-" + index, "Deployment " + index,
                        "2024-01-01T00:00:00.000+0000", null))
                .toList();
    }

    private static FlowableDeployment deployment(String id) {
        return deployment(id, "Deployment", null, null);
    }

    private static FlowableDeployment deployment(String id, String name, String time, String tenantId) {
        FlowableDeployment deployment = new FlowableDeployment();
        deployment.setId(id);
        deployment.setName(name);
        deployment.setDeploymentTime(time);
        deployment.setTenantId(tenantId);
        return deployment;
    }

    private static ListCall listCall(InvocationOnMock invocation) {
        return new ListCall(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2),
                invocation.getArgument(3), invocation.getArgument(4), invocation.getArgument(5),
                invocation.getArgument(6));
    }

    private record ListCall(Integer start, Integer size, String sort, String order, String nameLike,
                            String tenantId, Boolean withoutTenantId) {
    }
}
