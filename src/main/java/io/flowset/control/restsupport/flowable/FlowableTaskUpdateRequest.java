/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.Setter;

/**
 * Body of {@code PUT /runtime/tasks/{taskId}} for assignee changes. {@code assignee} is always serialized so
 * unassign sends {@code null} explicitly.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableTaskUpdateRequest {

    @JsonInclude(JsonInclude.Include.ALWAYS)
    private String assignee;
}