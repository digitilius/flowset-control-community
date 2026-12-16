/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import io.jmix.core.Sort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FlowableQueriesTest {

    @Test
    @DisplayName("Page carries an explicit size and no sort")
    void givenStartAndSize_whenList_thenSizeIsExplicit() {
        FlowableQueries.FlowableListQuery query = FlowableQueries.list(20, 50);

        assertThat(query.start()).isEqualTo(20);
        assertThat(query.size()).isEqualTo(50);
        assertThat(query.sort()).isNull();
        assertThat(query.order()).isNull();
        assertThat(FlowableQueries.toQueryString(query)).isEqualTo("start=20&size=50");
    }

    @Test
    @DisplayName("Only the first sort field the engine knows is sent")
    void givenSeveralOrders_whenList_thenFirstKnownFieldUsed() {
        Sort sort = Sort.by(Sort.Order.asc("unknown"), Sort.Order.desc("name"), Sort.Order.asc("id"));

        FlowableQueries.FlowableListQuery query = FlowableQueries.list(0, 25, sort, Map.of("name", "name", "id", "id"));

        assertThat(query.sort()).isEqualTo("name");
        assertThat(query.order()).isEqualTo(FlowableQueries.ORDER_DESC);
        assertThat(FlowableQueries.toQueryString(query)).isEqualTo("start=0&size=25&sort=name&order=desc");
    }

    @Test
    @DisplayName("Omitted size is rejected")
    void givenNonPositiveSize_whenList_thenRejected() {
        assertThatThrownBy(() -> FlowableQueries.list(0, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("explicit");
    }
}
