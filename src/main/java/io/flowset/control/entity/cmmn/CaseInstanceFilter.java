/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.entity.cmmn;

import io.jmix.core.entity.annotation.JmixGeneratedValue;
import io.jmix.core.entity.annotation.JmixId;
import io.jmix.core.metamodel.annotation.JmixEntity;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@JmixEntity
@Getter
@Setter
public class CaseInstanceFilter {

    @JmixGeneratedValue
    @JmixId
    protected UUID id;

    protected String caseInstanceId;

    protected String caseDefinitionId;

    protected String caseDefinitionKey;

    protected String businessKey;

    /**
     * When {@code true}, only active (runtime) instances are loaded. When {@code false}, only finished historic
     * instances ({@code finished=true}). When {@code null}, historic instances are loaded without a finished filter.
     *
     * @deprecated prefer {@link #instanceState}; kept for URL query backward compatibility
     */
    @Deprecated
    protected Boolean activeOnly;

    /**
     * When set to {@link CaseInstanceState#ACTIVE}, the runtime API is used. Otherwise historic instances are loaded,
     * optionally filtered by finished flag and engine state.
     */
    protected CaseInstanceState instanceState;
}