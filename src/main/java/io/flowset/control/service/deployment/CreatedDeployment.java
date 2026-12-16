/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.deployment;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;

/**
 * Result of creating a deployment, independent of the engine that accepted it.
 * <p>
 * Definition lists hold the identifiers of the definitions the engine reports as deployed. An empty list means the
 * engine reported none. Camunda may also return an empty list when duplicate filtering skipped every resource.
 */
public class CreatedDeployment {

    private final String id;
    private final String name;
    private final Instant deploymentTime;
    private final List<String> deployedProcessDefinitions;
    private final List<String> deployedDecisionDefinitions;
    private final List<String> deployedCaseDefinitions;

    public CreatedDeployment(@Nullable String id,
                             @Nullable String name,
                             @Nullable Instant deploymentTime,
                             @Nullable List<String> deployedProcessDefinitions,
                             @Nullable List<String> deployedDecisionDefinitions,
                             @Nullable List<String> deployedCaseDefinitions) {
        this.id = id;
        this.name = name;
        this.deploymentTime = deploymentTime;
        this.deployedProcessDefinitions = copy(deployedProcessDefinitions);
        this.deployedDecisionDefinitions = copy(deployedDecisionDefinitions);
        this.deployedCaseDefinitions = copy(deployedCaseDefinitions);
    }

    @Nullable
    public String getId() {
        return id;
    }

    @Nullable
    public String getName() {
        return name;
    }

    @Nullable
    public Instant getDeploymentTime() {
        return deploymentTime;
    }

    public List<String> getDeployedProcessDefinitions() {
        return deployedProcessDefinitions;
    }

    public List<String> getDeployedDecisionDefinitions() {
        return deployedDecisionDefinitions;
    }

    public List<String> getDeployedCaseDefinitions() {
        return deployedCaseDefinitions;
    }

    private static List<String> copy(@Nullable List<String> ids) {
        return ids == null ? List.of() : List.copyOf(ids);
    }
}
