/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import io.jmix.core.Sort;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/**
 * Paging and sorting for the Flowable Process API.
 * <p>
 * A list response is {@code {data, total, start, sort, order, size}}. The engine returns at most
 * {@link #DEFAULT_PAGE_SIZE} rows when {@code size} is omitted, so every list call must pass an explicit size.
 * Sorting accepts one {@code sort} field and one {@code order} ({@code asc} or {@code desc}); further orders are
 * dropped.
 */
public final class FlowableQueries {

    /**
     * Page size Flowable uses when the request does not set {@code size}.
     */
    public static final int DEFAULT_PAGE_SIZE = 10;

    public static final String ORDER_ASC = "asc";
    public static final String ORDER_DESC = "desc";

    private FlowableQueries() {
    }

    /**
     * A page with an explicit size and no sort.
     *
     * @param start zero-based index of the first row
     * @param size  number of rows to request, must be positive
     */
    public static FlowableListQuery list(int start, int size) {
        return list(start, size, null, Map.of());
    }

    /**
     * A page with an explicit size and at most one sort field.
     * <p>
     * The first order whose property is present in {@code propertyToFlowableField} is sent. Orders the engine cannot
     * sort by, and every order after the first accepted one, are not sent.
     *
     * @param start                    zero-based index of the first row
     * @param size                     number of rows to request, must be positive
     * @param sort                     grid sort, {@code null} if the list is not sorted
     * @param propertyToFlowableField  entity property name to the Flowable {@code sort} value
     */
    public static FlowableListQuery list(int start, int size, @Nullable Sort sort,
                                         Map<String, String> propertyToFlowableField) {
        if (start < 0) {
            throw new IllegalArgumentException("Flowable list start must be >= 0, got " + start);
        }
        if (size <= 0) {
            throw new IllegalArgumentException(
                    "Flowable list size must be explicit and positive (the engine defaults to "
                            + DEFAULT_PAGE_SIZE + " when size is omitted), got " + size);
        }

        String sortField = null;
        String order = null;
        if (sort != null) {
            for (Sort.Order sortOrder : sort.getOrders()) {
                String field = propertyToFlowableField.get(sortOrder.getProperty());
                if (field == null) {
                    continue;
                }
                sortField = field;
                order = sortOrder.getDirection() == Sort.Direction.DESC ? ORDER_DESC : ORDER_ASC;
                break;
            }
        }
        return new FlowableListQuery(start, size, sortField, order);
    }

    /**
     * Query string of {@code start}, {@code size} and, when set, {@code sort} and {@code order}.
     * Values are the fixed tokens this helper produces and are not URL-encoded.
     */
    public static String toQueryString(FlowableListQuery query) {
        StringBuilder queryString = new StringBuilder();
        queryString.append("start=").append(query.start());
        queryString.append("&size=").append(query.size());
        if (query.sort() != null) {
            queryString.append("&sort=").append(query.sort());
            queryString.append("&order=").append(query.order());
        }
        return queryString.toString();
    }

    /**
     * One Flowable list page. {@code sort} and {@code order} are {@code null} together when the page is not sorted.
     */
    public record FlowableListQuery(int start, int size, @Nullable String sort, @Nullable String order) {
    }
}
