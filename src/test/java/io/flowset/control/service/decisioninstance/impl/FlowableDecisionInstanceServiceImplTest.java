/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.decisioninstance.impl;

import feign.Request;
import feign.RequestTemplate;
import feign.RetryableException;
import io.flowset.control.entity.decisioninstance.HistoricDecisionInstanceShortData;
import io.flowset.control.entity.filter.DecisionInstanceFilter;
import io.flowset.control.mapper.FlowableDecisionInstanceMapper;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableDecisionAuditData;
import io.flowset.control.restsupport.flowable.FlowableDmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableHistoricDecisionExecution;
import io.flowset.control.service.decisiondefinition.impl.FlowableDmnClientFactory;
import io.flowset.control.service.decisioninstance.DecisionInstanceLoadContext;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.jmix.core.Sort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.http.ResponseEntity;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FlowableDecisionInstanceServiceImplTest {

    private final FlowableDmnApiClient api = mock(FlowableDmnApiClient.class);
    private final FlowableDmnClientFactory dmnClientFactory = mock(FlowableDmnClientFactory.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableDecisionInstanceMapper mapper = mock(FlowableDecisionInstanceMapper.class);
    private final List<ListCall> listCalls = new ArrayList<>();

    private FlowableDecisionInstanceServiceImpl service;

    @BeforeEach
    void setUp() {
        when(dmnClientFactory.createClient()).thenReturn(api);
        when(mapper.toDecisionInstance(any(FlowableHistoricDecisionExecution.class))).thenAnswer(invocation -> {
            FlowableHistoricDecisionExecution source = invocation.getArgument(0);
            HistoricDecisionInstanceShortData target = new HistoricDecisionInstanceShortData();
            target.setId(source.getId());
            target.setDecisionInstanceId(source.getId());
            return target;
        });
        when(mapper.toDecisionInstance(any(FlowableHistoricDecisionExecution.class), any()))
                .thenAnswer(invocation -> {
                    FlowableHistoricDecisionExecution source = invocation.getArgument(0);
                    HistoricDecisionInstanceShortData target = new HistoricDecisionInstanceShortData();
                    target.setId(source.getId());
                    return target;
                });

        listCalls.clear();
        when(api.listHistoricDecisionExecutions(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            listCalls.add(listCall(invocation));
            FlowableDataResponse<FlowableHistoricDecisionExecution> response = new FlowableDataResponse<>();
            response.setData(List.of(execution("exec-1")));
            response.setTotal(1);
            return ResponseEntity.ok(response);
        });

        service = new FlowableDecisionInstanceServiceImpl(dmnClientFactory, tenantProvider, mapper);
    }

    @Test
    @DisplayName("List query maps supported filters and sorts evaluationTime to startTime")
    void givenFilters_whenFindAllHistoryDecisionInstances_thenFlowableQueryUsed() {
        when(tenantProvider.getCurrentUserTenantId()).thenReturn("tenant-a");
        DecisionInstanceFilter filter = new DecisionInstanceFilter();
        filter.setDecisionInstanceId("exec-1");
        filter.setDecisionDefinitionId("credit-check:1:abc");
        filter.setDecisionDefinitionKey("credit-check");
        filter.setProcessInstanceId("pi-1");
        filter.setActivityId("task-approve");
        filter.setProcessDefinitionId("pd-should-ignore");
        filter.setEvaluatedAfter(OffsetDateTime.parse("2024-01-01T00:00:00Z"));

        List<HistoricDecisionInstanceShortData> result = service.findAllHistoryDecisionInstances(
                new DecisionInstanceLoadContext()
                        .setFilter(filter)
                        .setFirstResult(2)
                        .setMaxResults(25)
                        .setSort(Sort.by(Sort.Direction.DESC, "evaluationTime")));

        assertThat(result).hasSize(1);
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.id()).isEqualTo("exec-1");
            assertThat(call.decisionDefinitionId()).isEqualTo("credit-check:1:abc");
            assertThat(call.decisionKey()).isEqualTo("credit-check");
            assertThat(call.instanceId()).isEqualTo("pi-1");
            assertThat(call.activityId()).isEqualTo("task-approve");
            assertThat(call.tenantId()).isEqualTo("tenant-a");
            assertThat(call.start()).isEqualTo(2);
            assertThat(call.size()).isEqualTo(25);
            assertThat(call.sort()).isEqualTo("startTime");
            assertThat(call.order()).isEqualTo("desc");
        });
    }

    @Test
    @DisplayName("getById loads execution and auditdata")
    void givenExecution_whenGetById_thenAuditRequested() {
        FlowableHistoricDecisionExecution execution = execution("exec-9");
        FlowableDecisionAuditData audit = new FlowableDecisionAuditData();
        when(api.getHistoricDecisionExecution("exec-9")).thenReturn(ResponseEntity.ok(execution));
        when(api.getHistoricDecisionExecutionAuditData("exec-9")).thenReturn(ResponseEntity.ok(audit));

        assertThat(service.getById("exec-9")).isNotNull();
        verify(api).getHistoricDecisionExecutionAuditData("exec-9");
        verify(mapper).toDecisionInstance(execution, audit);
    }

    @Test
    @DisplayName("Missing execution returns null without audit call")
    void givenMissingExecution_whenGetById_thenNullAndNoAudit() {
        when(api.getHistoricDecisionExecution("missing")).thenReturn(ResponseEntity.ok(null));

        assertThat(service.getById("missing")).isNull();
        verify(api, never()).getHistoricDecisionExecutionAuditData(any());
    }

    @Test
    @DisplayName("Count uses total from list response")
    void givenFilter_whenGetHistoryDecisionInstancesCount_thenTotalReturned() {
        DecisionInstanceFilter filter = new DecisionInstanceFilter();
        filter.setDecisionDefinitionKey("credit-check");

        assertThat(service.getHistoryDecisionInstancesCount(filter)).isEqualTo(1);
        assertThat(listCalls).singleElement().satisfies(call -> {
            assertThat(call.start()).isZero();
            assertThat(call.size()).isEqualTo(1);
            assertThat(call.decisionKey()).isEqualTo("credit-check");
        });
    }

    @Test
    @DisplayName("Connection errors on list return empty list")
    void givenConnectionError_whenFindAll_thenEmptyList() {
        RetryableException connectionFailure = new RetryableException(
                -1,
                "connection failed",
                Request.HttpMethod.GET,
                new ConnectException("connection failed"),
                0L,
                Request.create(Request.HttpMethod.GET,
                        "http://localhost/dmn-api/dmn-history/historic-decision-executions",
                        java.util.Map.of(), null, StandardCharsets.UTF_8, new RequestTemplate()));
        when(api.listHistoricDecisionExecutions(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any())).thenThrow(connectionFailure);

        assertThat(service.findAllHistoryDecisionInstances(new DecisionInstanceLoadContext())).isEmpty();
    }

    @Test
    @DisplayName("Count by decision definition id delegates to history count filter")
    void givenDefinitionId_whenGetCountByDecisionDefinitionId_thenFilterApplied() {
        assertThat(service.getCountByDecisionDefinitionId("credit-check:1:abc")).isEqualTo(1);
        assertThat(listCalls.getFirst().decisionDefinitionId()).isEqualTo("credit-check:1:abc");
    }

    private static FlowableHistoricDecisionExecution execution(String id) {
        FlowableHistoricDecisionExecution execution = new FlowableHistoricDecisionExecution();
        execution.setId(id);
        execution.setDecisionKey("credit-check");
        execution.setTenantId("");
        return execution;
    }

    private static ListCall listCall(InvocationOnMock invocation) {
        return new ListCall(
                invocation.getArgument(0),
                invocation.getArgument(3),
                invocation.getArgument(4),
                invocation.getArgument(6),
                invocation.getArgument(11),
                invocation.getArgument(1),
                invocation.getArgument(13),
                invocation.getArgument(14),
                invocation.getArgument(15),
                invocation.getArgument(16));
    }

    private record ListCall(String id, String decisionKey, String activityId, String instanceId,
                            String tenantId, String decisionDefinitionId, Integer start, Integer size,
                            String sort, String order) {
    }
}