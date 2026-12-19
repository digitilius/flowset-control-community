/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.cmmn.impl;

import feign.Request;
import feign.RequestTemplate;
import feign.RetryableException;
import io.flowset.control.entity.cmmn.CaseInstanceData;
import io.flowset.control.entity.cmmn.CaseInstanceFilter;
import io.flowset.control.entity.cmmn.CaseInstanceState;
import io.flowset.control.entity.cmmn.CaseMilestoneData;
import io.flowset.control.entity.cmmn.CaseStageData;
import io.flowset.control.entity.cmmn.CmmnHumanTaskData;
import io.flowset.control.entity.cmmn.PlanItemInstanceData;
import io.flowset.control.entity.variable.VariableInstanceData;
import io.flowset.control.exception.EngineConnectionFailedException;
import io.flowset.control.exception.RemoteProcessEngineException;
import io.flowset.control.mapper.FlowableCaseInstanceMapper;
import io.flowset.control.restsupport.flowable.FlowableCaseDefinition;
import io.flowset.control.restsupport.flowable.FlowableCaseInstance;
import io.flowset.control.restsupport.flowable.FlowableCaseStage;
import io.flowset.control.restsupport.flowable.FlowableCmmnApiClient;
import io.flowset.control.restsupport.flowable.FlowableCmmnHistoricVariableInstance;
import io.flowset.control.restsupport.flowable.FlowableCmmnTask;
import io.flowset.control.restsupport.flowable.FlowableCmmnTaskActionRequest;
import io.flowset.control.restsupport.flowable.FlowableCmmnTaskUpdateRequest;
import io.flowset.control.restsupport.flowable.FlowableDataResponse;
import io.flowset.control.restsupport.flowable.FlowableHistoricCaseInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricMilestoneInstance;
import io.flowset.control.restsupport.flowable.FlowableHistoricPlanItemInstance;
import io.flowset.control.restsupport.flowable.FlowablePlanItemInstance;
import io.flowset.control.restsupport.flowable.FlowableRestVariable;
import io.flowset.control.service.cmmn.CaseInstanceLoadContext;
import io.flowset.control.service.cmmn.CaseInstanceStartRequest;
import io.flowset.control.service.engine.EngineTenantProvider;
import io.jmix.core.Sort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.http.ResponseEntity;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FlowableCaseInstanceServiceImplTest {

    private final FlowableCmmnApiClient api = mock(FlowableCmmnApiClient.class);
    private final FlowableCmmnClientFactory cmmnClientFactory = mock(FlowableCmmnClientFactory.class);
    private final EngineTenantProvider tenantProvider = mock(EngineTenantProvider.class);
    private final FlowableCaseInstanceMapper mapper = mock(FlowableCaseInstanceMapper.class);
    private final List<RuntimeListCall> runtimeListCalls = new ArrayList<>();
    private final List<HistoricListCall> historicListCalls = new ArrayList<>();
    private FlowableCaseInstanceServiceImpl service;
    private Function<RuntimeListCall, FlowableDataResponse<FlowableCaseInstance>> runtimeListResponder;
    private Function<HistoricListCall, FlowableDataResponse<FlowableHistoricCaseInstance>> historicListResponder;

    @BeforeEach
    void setUp() {
        when(cmmnClientFactory.createClient()).thenReturn(api);
        when(mapper.toCaseInstanceData(any(FlowableCaseInstance.class))).thenAnswer(invocation -> {
            FlowableCaseInstance source = invocation.getArgument(0);
            CaseInstanceData target = new CaseInstanceData();
            target.setId(source.getId());
            target.setCaseInstanceId(source.getId());
            target.setCaseDefinitionId(source.getCaseDefinitionId());
            target.setCaseDefinitionName(source.getCaseDefinitionName());
            target.setActive(true);
            return target;
        });
        when(mapper.toCaseInstanceData(any(FlowableHistoricCaseInstance.class))).thenAnswer(invocation -> {
            FlowableHistoricCaseInstance source = invocation.getArgument(0);
            CaseInstanceData target = new CaseInstanceData();
            target.setId(source.getId());
            target.setCaseInstanceId(source.getId());
            target.setCaseDefinitionId(source.getCaseDefinitionId());
            target.setCaseDefinitionName(source.getCaseDefinitionName());
            target.setActive(false);
            target.setInstanceState(CaseInstanceState.COMPLETED);
            return target;
        });
        when(mapper.toCaseStageData(any())).thenAnswer(invocation -> {
            FlowableCaseStage source = invocation.getArgument(0);
            CaseStageData target = new CaseStageData();
            target.setId(source.getId());
            target.setName(source.getName());
            return target;
        });
        when(mapper.toPlanItemInstanceData(any(FlowablePlanItemInstance.class))).thenAnswer(invocation -> {
            PlanItemInstanceData target = new PlanItemInstanceData();
            target.setId("pi-1");
            return target;
        });
        when(mapper.toPlanItemInstanceData(any(FlowableHistoricPlanItemInstance.class))).thenAnswer(invocation -> {
            PlanItemInstanceData target = new PlanItemInstanceData();
            target.setId("hpi-1");
            return target;
        });
        when(mapper.toCaseMilestoneData(any())).thenAnswer(invocation -> {
            CaseMilestoneData target = new CaseMilestoneData();
            target.setId("ms-1");
            return target;
        });
        when(mapper.fromRestVariable(any(), anyString())).thenAnswer(invocation -> {
            FlowableRestVariable variable = invocation.getArgument(0);
            VariableInstanceData data = new VariableInstanceData();
            data.setName(variable.getName());
            data.setValue(variable.getValue());
            return data;
        });
        when(mapper.toCmmnHumanTaskData(any())).thenAnswer(invocation -> {
            FlowableCmmnTask task = invocation.getArgument(0);
            CmmnHumanTaskData data = new CmmnHumanTaskData();
            data.setId(task.getId());
            data.setName(task.getName());
            return data;
        });

        runtimeListCalls.clear();
        historicListCalls.clear();
        runtimeListResponder = call -> pageRuntime(List.of(), 0);
        historicListResponder = call -> pageHistoric(List.of(), 0);

        when(api.listCaseInstances(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    RuntimeListCall call = runtimeListCall(invocation);
                    runtimeListCalls.add(call);
                    return ResponseEntity.ok(runtimeListResponder.apply(call));
                });
        when(api.listHistoricCaseInstances(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    HistoricListCall call = historicListCall(invocation);
                    historicListCalls.add(call);
                    return ResponseEntity.ok(historicListResponder.apply(call));
                });

        service = new FlowableCaseInstanceServiceImpl(cmmnClientFactory, tenantProvider, mapper);
    }

    @Test
    @DisplayName("Plain UUID caseDefinitionId resolves key and version via case definition lookup")
    void givenUuidDefinitionId_whenFindAll_thenKeyResolvedOncePerDefinition() {
        String sharedDefUuid = "6bc754d1-fb40-11f1-9b47-debc5ac7102a";
        String otherDefUuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
        FlowableHistoricCaseInstance first = historic("ci-1");
        first.setCaseDefinitionId(sharedDefUuid);
        FlowableHistoricCaseInstance second = historic("ci-2");
        second.setCaseDefinitionId(sharedDefUuid);
        FlowableHistoricCaseInstance third = historic("ci-3");
        third.setCaseDefinitionId(otherDefUuid);

        historicListResponder = call -> pageHistoric(List.of(first, second, third), 3);

        FlowableCaseDefinition loanDefinition = new FlowableCaseDefinition();
        loanDefinition.setKey("loan-case");
        loanDefinition.setVersion(3);
        loanDefinition.setName("Loan case");
        when(api.getCaseDefinition(sharedDefUuid)).thenReturn(ResponseEntity.ok(loanDefinition));

        FlowableCaseDefinition otherDefinition = new FlowableCaseDefinition();
        otherDefinition.setKey("support-case");
        otherDefinition.setVersion(1);
        when(api.getCaseDefinition(otherDefUuid)).thenReturn(ResponseEntity.ok(otherDefinition));

        List<CaseInstanceData> result = service.findAll(new CaseInstanceLoadContext()
                .setFirstResult(0)
                .setMaxResults(20));

        assertThat(result).hasSize(3);
        assertThat(result.stream().filter(row -> "ci-1".equals(row.getCaseInstanceId())))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.getCaseDefinitionKey()).isEqualTo("loan-case");
                    assertThat(row.getCaseDefinitionVersion()).isEqualTo(3);
                    assertThat(row.getCaseDefinitionName()).isEqualTo("Loan case");
                });
        assertThat(result.stream().filter(row -> "ci-3".equals(row.getCaseInstanceId())))
                .singleElement()
                .satisfies(row -> assertThat(row.getCaseDefinitionKey()).isEqualTo("support-case"));
        verify(api, times(1)).getCaseDefinition(sharedDefUuid);
        verify(api, times(1)).getCaseDefinition(otherDefUuid);
    }

    @Test
    @DisplayName("Active-only filter loads runtime case instances with paging")
    void givenActiveOnly_whenFindAll_thenRuntimeQueryUsed() {
        CaseInstanceFilter filter = new CaseInstanceFilter();
        filter.setActiveOnly(true);
        filter.setCaseDefinitionKey("loan-case");
        runtimeListResponder = call -> pageRuntime(List.of(runtime("ci-1")), 1);

        List<CaseInstanceData> result = service.findAll(new CaseInstanceLoadContext()
                .setFilter(filter)
                .setFirstResult(0)
                .setMaxResults(20)
                .setSort(Sort.by(Sort.Direction.DESC, "startTime")));

        assertThat(result).hasSize(1);
        assertThat(historicListCalls).isEmpty();
        assertThat(runtimeListCalls).singleElement().satisfies(call -> {
            assertThat(call.caseDefinitionKey()).isEqualTo("loan-case");
            assertThat(call.size()).isEqualTo(20);
            assertThat(call.sort()).isEqualTo("startTime");
            assertThat(call.order()).isEqualTo("desc");
        });
    }

    @Test
    @DisplayName("Finished filter loads historic case instances with finished=true")
    void givenFinishedOnly_whenFindAll_thenHistoricFinishedSent() {
        CaseInstanceFilter filter = new CaseInstanceFilter();
        filter.setActiveOnly(false);
        filter.setBusinessKey("BK-1");
        historicListResponder = call -> pageHistoric(List.of(historic("ci-done")), 1);

        List<CaseInstanceData> result = service.findAll(new CaseInstanceLoadContext().setFilter(filter));

        assertThat(result).singleElement().satisfies(row -> assertThat(row.getActive()).isFalse());
        assertThat(runtimeListCalls).isEmpty();
        assertThat(historicListCalls).singleElement().satisfies(call -> {
            assertThat(call.businessKey()).isEqualTo("BK-1");
            assertThat(call.finished()).isTrue();
        });
    }

    @Test
    @DisplayName("Terminated state filter queries historic API with state=terminated")
    void givenTerminatedState_whenFindAll_thenHistoricStateSent() {
        CaseInstanceFilter filter = new CaseInstanceFilter();
        filter.setInstanceState(CaseInstanceState.TERMINATED);
        historicListResponder = call -> pageHistoric(List.of(historic("ci-term")), 1);

        service.findAll(new CaseInstanceLoadContext().setFilter(filter));

        assertThat(runtimeListCalls).isEmpty();
        assertThat(historicListCalls).singleElement().satisfies(call -> {
            assertThat(call.finished()).isTrue();
            assertThat(call.state()).isEqualTo("terminated");
        });
    }

    @Test
    @DisplayName("getById prefers runtime and falls back to historic")
    void givenIds_whenGetById_thenRuntimeThenHistoric() {
        when(api.getCaseInstance("active")).thenReturn(ResponseEntity.ok(runtime("active")));
        when(api.getCaseInstance("done")).thenThrow(remoteNotFound());
        when(api.getHistoricCaseInstance("done")).thenReturn(ResponseEntity.ok(historic("done")));

        assertThat(service.getById("active").getId()).isEqualTo("active");
        assertThat(service.getById("done").getId()).isEqualTo("done");
    }

    @Test
    @DisplayName("Stage overview uses runtime endpoint for active instances")
    void givenActiveCase_whenGetStageOverview_thenRuntimeStagesLoaded() {
        when(api.getCaseInstance("ci-1")).thenReturn(ResponseEntity.ok(runtime("ci-1")));
        when(api.getCaseInstanceStageOverview("ci-1")).thenReturn(ResponseEntity.ok(List.of(stage("s1", "Stage 1"))));

        assertThat(service.getStageOverview("ci-1")).extracting(CaseStageData::getName).containsExactly("Stage 1");
    }

    @Test
    @DisplayName("Plan items use historic endpoint for completed cases")
    void givenCompletedCase_whenFindPlanItemInstances_thenHistoricEndpointUsed() {
        when(api.getCaseInstance("ci-1")).thenThrow(remoteNotFound());
        when(api.getHistoricCaseInstance("ci-1")).thenReturn(ResponseEntity.ok(historic("ci-1")));
        FlowableDataResponse<FlowableHistoricPlanItemInstance> response = new FlowableDataResponse<>();
        response.setData(List.of(historicPlanItem()));
        response.setTotal(1);
        when(api.listHistoricPlanItemInstances(eq("ci-1"), isNull(), isNull(), eq(0), eq(500), isNull(), isNull()))
                .thenReturn(ResponseEntity.ok(response));

        assertThat(service.findPlanItemInstances("ci-1")).extracting(PlanItemInstanceData::getId).containsExactly("hpi-1");
    }

    @Test
    @DisplayName("Variables load from runtime for active instances")
    void givenActiveCase_whenFindVariables_thenRuntimeVariablesMapped() {
        when(api.getCaseInstance("ci-1")).thenReturn(ResponseEntity.ok(runtime("ci-1")));
        FlowableRestVariable variable = new FlowableRestVariable();
        variable.setName("amount");
        variable.setType("integer");
        variable.setValue(10);
        when(api.getCaseInstanceVariables("ci-1")).thenReturn(ResponseEntity.ok(List.of(variable)));

        assertThat(service.findVariables("ci-1")).singleElement().satisfies(row -> {
            assertThat(row.getName()).isEqualTo("amount");
            assertThat(row.getValue()).isEqualTo(10);
        });
    }

    @Test
    @DisplayName("Active case falls back to case definition diagram when instance diagram is missing")
    void givenMissingInstanceDiagram_whenGetDiagramImage_thenDefinitionDiagramReturned() {
        FlowableCaseInstance active = runtime("ci-1");
        active.setCaseDefinitionId("loan-case:1:abc");
        when(api.getCaseInstance("ci-1")).thenReturn(ResponseEntity.ok(active));
        when(api.getCaseInstanceDiagram("ci-1")).thenThrow(remoteNotFound());
        byte[] png = new byte[]{0x50, 0x4E, 0x47};
        when(api.getCaseDefinitionImage("loan-case:1:abc")).thenReturn(ResponseEntity.ok(png));

        assertThat(service.getDiagramImage("ci-1")).isEqualTo(png);
    }

    @Test
    @DisplayName("Finished case uses case definition diagram when runtime diagram is unavailable")
    void givenHistoricCase_whenGetDiagramImage_thenDefinitionDiagramReturned() {
        when(api.getCaseInstance("ci-1")).thenThrow(remoteNotFound());
        FlowableHistoricCaseInstance historic = historic("ci-1");
        historic.setCaseDefinitionId("loan-case:2:abc");
        when(api.getHistoricCaseInstance("ci-1")).thenReturn(ResponseEntity.ok(historic));
        byte[] png = new byte[]{1, 2, 3};
        when(api.getCaseDefinitionImage("loan-case:2:abc")).thenReturn(ResponseEntity.ok(png));

        assertThat(service.getDiagramImage("ci-1")).isEqualTo(png);
        verify(api, org.mockito.Mockito.never()).getCaseInstanceDiagram(anyString());
    }

    @Test
    @DisplayName("Terminate deletes active runtime case instance")
    void givenActiveCase_whenTerminate_thenDeleteCalled() {
        when(api.getCaseInstance("ci-1")).thenReturn(ResponseEntity.ok(runtime("ci-1")));
        when(api.deleteCaseInstance("ci-1")).thenReturn(ResponseEntity.ok().build());

        service.terminate("ci-1");

        verify(api).deleteCaseInstance("ci-1");
    }

    @Test
    @DisplayName("Human task claim uses CMMN task action endpoint")
    void givenTask_whenClaimHumanTask_thenClaimActionPosted() {
        ArgumentCaptor<FlowableCmmnTaskActionRequest> captor = ArgumentCaptor.forClass(FlowableCmmnTaskActionRequest.class);
        when(api.executeCmmnTaskAction(eq("task-1"), any())).thenReturn(ResponseEntity.ok().build());

        service.claimHumanTask("task-1", "kermit");

        verify(api).executeCmmnTaskAction(eq("task-1"), captor.capture());
        assertThat(captor.getValue().getAction()).isEqualTo("claim");
        assertThat(captor.getValue().getAssignee()).isEqualTo("kermit");
    }

    @Test
    @DisplayName("Human task unclaim clears assignee via task update")
    void givenTask_whenUnclaimHumanTask_thenAssigneeCleared() {
        ArgumentCaptor<FlowableCmmnTaskUpdateRequest> captor = ArgumentCaptor.forClass(FlowableCmmnTaskUpdateRequest.class);
        when(api.updateCmmnTask(eq("task-1"), any())).thenReturn(ResponseEntity.ok(new FlowableCmmnTask()));

        service.unclaimHumanTask("task-1");

        verify(api).updateCmmnTask(eq("task-1"), captor.capture());
        assertThat(captor.getValue().getAssignee()).isNull();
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
                Request.create(Request.HttpMethod.GET, "http://localhost/cmmn-api/cmmn-runtime/case-instances",
                        java.util.Map.of(), null, StandardCharsets.UTF_8, new RequestTemplate()));
        when(api.listHistoricCaseInstances(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(connectionFailure);

        assertThatThrownBy(() -> service.findAll(new CaseInstanceLoadContext()))
                .isInstanceOf(EngineConnectionFailedException.class);
    }

    private static RemoteProcessEngineException remoteNotFound() {
        return new RemoteProcessEngineException("Not found")
                .withEngineExceptionType("Not found")
                .withResponseMessage("Could not find resource.");
    }

    private static FlowableDataResponse<FlowableCaseInstance> pageRuntime(List<FlowableCaseInstance> data, long total) {
        FlowableDataResponse<FlowableCaseInstance> response = new FlowableDataResponse<>();
        response.setData(data);
        response.setTotal(total);
        return response;
    }

    private static FlowableDataResponse<FlowableHistoricCaseInstance> pageHistoric(
            List<FlowableHistoricCaseInstance> data, long total) {
        FlowableDataResponse<FlowableHistoricCaseInstance> response = new FlowableDataResponse<>();
        response.setData(data);
        response.setTotal(total);
        return response;
    }

    private static FlowableCaseInstance runtime(String id) {
        FlowableCaseInstance instance = new FlowableCaseInstance();
        instance.setId(id);
        instance.setBusinessKey("bk");
        return instance;
    }

    private static FlowableHistoricCaseInstance historic(String id) {
        FlowableHistoricCaseInstance instance = new FlowableHistoricCaseInstance();
        instance.setId(id);
        instance.setEndTime("2026-01-01T00:00:00.000+0000");
        return instance;
    }

    private static FlowableCaseStage stage(String id, String name) {
        FlowableCaseStage stage = new FlowableCaseStage();
        stage.setId(id);
        stage.setName(name);
        return stage;
    }

    private static FlowableHistoricPlanItemInstance historicPlanItem() {
        return new FlowableHistoricPlanItemInstance();
    }

    private static RuntimeListCall runtimeListCall(InvocationOnMock invocation) {
        return new RuntimeListCall(
                invocation.getArgument(0),
                invocation.getArgument(1),
                invocation.getArgument(2),
                invocation.getArgument(3),
                invocation.getArgument(6),
                invocation.getArgument(7),
                invocation.getArgument(8),
                invocation.getArgument(9));
    }

    private static HistoricListCall historicListCall(InvocationOnMock invocation) {
        return new HistoricListCall(
                invocation.getArgument(0),
                invocation.getArgument(1),
                invocation.getArgument(2),
                invocation.getArgument(3),
                invocation.getArgument(4),
                invocation.getArgument(5),
                invocation.getArgument(8),
                invocation.getArgument(9),
                invocation.getArgument(10),
                invocation.getArgument(11));
    }

    private record RuntimeListCall(String id, String caseDefinitionId, String caseDefinitionKey, String businessKey,
                                   Integer start, Integer size, String sort, String order) {
    }

    private record HistoricListCall(String caseInstanceId, String caseDefinitionId, String caseDefinitionKey,
                                    String businessKey, Boolean finished, String state, Integer start, Integer size,
                                    String sort, String order) {
    }
}