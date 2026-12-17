/*
 * Copyright (c) Haulmont 2024. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.entity.engine;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.jspecify.annotations.Nullable;


public enum EngineType implements EnumClass<String> {

    CAMUNDA_7("Camunda 7", EngineFamily.CAMUNDA_7),
    OPERATON("OPERATON", EngineFamily.CAMUNDA_7),
    FLUXNOVA("FLUXNOVA", EngineFamily.CAMUNDA_7),
    CIB_SEVEN("CIB_SEVEN", EngineFamily.CAMUNDA_7),
    /**
     * Flowable BPMN engine (Process API). A separate family: it does not speak the Camunda 7 REST API.
     */
    FLOWABLE("FLOWABLE", EngineFamily.FLOWABLE);

    private final String id;
    private final EngineFamily family;

    EngineType(String id, @Nullable EngineFamily family) {
        this.id = id;
        this.family = family;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public EngineFamily getFamily() {
        return family;
    }

    public boolean isCamunda7Compatible() {
        return family == EngineFamily.CAMUNDA_7;
    }

    /**
     * Deployment upload and BPMN process-definition deploy actions (Phase 3–4).
     */
    public boolean supportsDeploymentUpload() {
        return family == EngineFamily.CAMUNDA_7 || family == EngineFamily.FLOWABLE;
    }

    /**
     * Process-definition version delete actions (Phase 4b).
     */
    public boolean supportsProcessDefinitionDelete() {
        return supportsDeploymentUpload();
    }

    /**
     * Camunda duplicate filtering on deployment ({@code skipUnchangedResources}); not supported by Flowable.
     */
    public boolean supportsCamundaDeploymentDuplicateFiltering() {
        return isCamunda7Compatible();
    }

    /**
     * {@code skipCustomListeners} / {@code skipIoMappings} on deployment delete (Camunda REST only).
     */
    public boolean supportsCamundaDeploymentDeleteSkipFlags() {
        return isCamunda7Compatible();
    }

    /**
     * {@code skipCustomListeners}, {@code skipIoMappings}, {@code skipSubprocesses} on process-instance termination.
     */
    public boolean supportsCamundaProcessInstanceTerminateSkipFlags() {
        return isCamunda7Compatible();
    }

    /**
     * DMN decision-definition deploy (Phase 6).
     */
    public boolean supportsDecisionDefinitionDeploy() {
        return isCamunda7Compatible();
    }

    /**
     * Job activate/suspend/retry UI (Phase 5).
     */
    public boolean supportsJobManagementUi() {
        return isCamunda7Compatible();
    }

    /**
     * External-task retry UI and runtime external-tasks tab (Phase 7).
     */
    public boolean supportsExternalTaskUi() {
        return isCamunda7Compatible();
    }

    /**
     * Incident history, runtime incidents tab, and terminate-reason incident grid (Phase 5).
     */
    public boolean supportsIncidentUi() {
        return isCamunda7Compatible();
    }

    /**
     * Dashboard card combining running instances with open incidents (Phase 5).
     */
    public boolean supportsDashboardIncidentsCard() {
        return isCamunda7Compatible();
    }

    /**
     * Called-element binding version columns on process-definition detail tabs (Camunda-specific metadata).
     */
    public boolean supportsCalledElementBindingVersionUi() {
        return isCamunda7Compatible();
    }

    @Nullable
    public static EngineType fromId(String id) {
        for (EngineType at : EngineType.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }

}