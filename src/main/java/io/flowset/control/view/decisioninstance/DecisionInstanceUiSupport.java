/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.decisioninstance;

import io.flowset.control.entity.engine.EngineType;
import io.flowset.control.service.engine.EngineService;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * UI rules for decision-instance screens that depend on engine capabilities.
 */
@Component("control_DecisionInstanceUiSupport")
public class DecisionInstanceUiSupport {

    protected final EngineService engineService;

    public DecisionInstanceUiSupport(EngineService engineService) {
        this.engineService = engineService;
    }

    /**
     * Camunda history supports {@code evaluatedAfter} / {@code evaluatedBefore}; Flowable DMN history does not.
     */
    public boolean supportsEvaluationTimeRangeFilter() {
        return isCamunda7CompatibleEngine();
    }

    /**
     * Process-definition filters and columns are not available on Flowable decision executions.
     */
    public boolean supportsProcessDefinitionFilter() {
        return isCamunda7CompatibleEngine();
    }

    protected boolean isCamunda7CompatibleEngine() {
        EngineType engineType = engineService.getSelectedEngineType();
        return engineType == null || engineType.isCamunda7Compatible();
    }
}