/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * Flowable list envelope: {@code data} is the page, {@code total} is the number of matches, {@code start} and
 * {@code size} echo the request.
 *
 * @param <T> row type
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowableDataResponse<T> {

    private List<T> data;
    private long total;
    private int start;
    private String sort;
    private String order;
    private int size;
}
