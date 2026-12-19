/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.cmmn;

import io.flowset.control.entity.variable.VariableInstanceData;
import lombok.Getter;
import lombok.Setter;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;

@Getter
@Setter
public class CaseInstanceStartRequest {

    @Nullable
    protected String caseDefinitionId;

    @Nullable
    protected String caseDefinitionKey;

    @Nullable
    protected String businessKey;

    @Nullable
    protected String name;

    protected List<VariableInstanceData> variables = List.of();

    public CaseInstanceStartRequest setVariables(@Nullable Collection<VariableInstanceData> variables) {
        this.variables = variables == null ? List.of() : List.copyOf(variables);
        return this;
    }
}