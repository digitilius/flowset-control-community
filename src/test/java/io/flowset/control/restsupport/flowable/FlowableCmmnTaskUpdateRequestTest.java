/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FlowableCmmnTaskUpdateRequestTest {

    private final ObjectMapper objectMapper = new ObjectMapper()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    @Test
    @DisplayName("Unclaim serializes null assignee so the engine clears the assignee")
    void givenNullAssignee_whenSerialize_thenAssigneeNullInJson() throws Exception {
        FlowableCmmnTaskUpdateRequest request = new FlowableCmmnTaskUpdateRequest();
        request.setAssignee(null);

        String json = objectMapper.writeValueAsString(request);

        assertThat(json).contains("\"assignee\":null");
    }
}