/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;

/**
 * Date formats used by the Flowable Process API.
 * <p>
 * Published examples use both an ISO offset with a colon ({@code +02:00}) and an RFC 822 offset ({@code +0000}).
 * A single {@link DateTimeFormatter} pattern letter cannot accept both, so the formatter tries them in order.
 */
public final class FlowableDateFormats {

    /**
     * Local date-time plus an offset written as {@code +02:00}, {@code +0200}, {@code +02} or {@code Z}.
     * The fraction of a second is optional.
     */
    public static final DateTimeFormatter OFFSET_DATE_TIME = new DateTimeFormatterBuilder()
            .append(DateTimeFormatter.ISO_LOCAL_DATE)
            .appendLiteral('T')
            .appendValue(ChronoField.HOUR_OF_DAY, 2)
            .appendLiteral(':')
            .appendValue(ChronoField.MINUTE_OF_HOUR, 2)
            .appendLiteral(':')
            .appendValue(ChronoField.SECOND_OF_MINUTE, 2)
            .optionalStart()
            .appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true)
            .optionalEnd()
            .appendPattern("[XXX][XX][X]")
            .toFormatter();

    /**
     * Outbound dates for Flowable query and REST bodies. Do not use {@link #OFFSET_DATE_TIME} for formatting: its
     * optional offset sections emit duplicate zone text when formatting.
     */
    public static final DateTimeFormatter OFFSET_DATE_TIME_FORMAT = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    public static String formatOffsetDateTime(OffsetDateTime value) {
        return OFFSET_DATE_TIME_FORMAT.format(value);
    }

    private FlowableDateFormats() {
    }
}
