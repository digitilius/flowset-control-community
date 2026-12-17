/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class FlowableDateFormatsTest {

    @Test
    @DisplayName("Offset with a colon is accepted")
    void givenColonOffset_whenParse_thenOffsetReturned() {
        OffsetDateTime parsed = OffsetDateTime.parse("2010-10-13T14:54:26.750+02:00", FlowableDateFormats.OFFSET_DATE_TIME);

        assertThat(parsed.getOffset()).isEqualTo(ZoneOffset.ofHours(2));
    }

    @Test
    @DisplayName("Offset without a colon is accepted")
    void givenRfc822Offset_whenParse_thenOffsetReturned() {
        OffsetDateTime parsed = OffsetDateTime.parse("2010-10-13T14:54:26.750+0000", FlowableDateFormats.OFFSET_DATE_TIME);

        assertThat(parsed.getOffset()).isEqualTo(ZoneOffset.UTC);
    }

    @Test
    @DisplayName("Negative offset without a colon is accepted")
    void givenNegativeRfc822Offset_whenParse_thenOffsetReturned() {
        OffsetDateTime parsed = OffsetDateTime.parse("2026-10-06T16:40:13.533-0500", FlowableDateFormats.OFFSET_DATE_TIME);

        assertThat(parsed.getOffset()).isEqualTo(ZoneOffset.ofHours(-5));
    }

    @Test
    @DisplayName("Zulu marker is accepted")
    void givenZulu_whenParse_thenUtcReturned() {
        OffsetDateTime parsed = OffsetDateTime.parse("2010-10-13T14:54:26.750Z", FlowableDateFormats.OFFSET_DATE_TIME);

        assertThat(parsed.getOffset()).isEqualTo(ZoneOffset.UTC);
    }

    @Test
    @DisplayName("Date without a fraction of a second is accepted")
    void givenNoFraction_whenParse_thenOffsetReturned() {
        OffsetDateTime parsed = OffsetDateTime.parse("2010-10-13T14:54:26+02:00", FlowableDateFormats.OFFSET_DATE_TIME);

        assertThat(parsed.getOffset()).isEqualTo(ZoneOffset.ofHours(2));
        assertThat(parsed.toLocalDateTime().getSecond()).isEqualTo(26);
    }

    @Test
    @DisplayName("UTC formatting emits a single Z suffix")
    void givenUtc_whenFormatOffsetDateTime_thenIsoZulu() {
        OffsetDateTime utc = OffsetDateTime.of(2026, 12, 9, 21, 0, 0, 0, ZoneOffset.UTC);

        String formatted = FlowableDateFormats.formatOffsetDateTime(utc);

        assertThat(formatted).isEqualTo("2026-12-09T21:00:00Z");
        assertThat(formatted).doesNotEndWith("ZZZ");
    }

    @Test
    @DisplayName("Non-UTC formatting emits one colon offset")
    void givenOffsetPlusThree_whenFormatOffsetDateTime_thenSingleOffset() {
        OffsetDateTime shifted = OffsetDateTime.of(2026, 12, 9, 21, 0, 0, 0, ZoneOffset.ofHours(3));

        String formatted = FlowableDateFormats.formatOffsetDateTime(shifted);

        assertThat(formatted).endsWith("+03:00");
        assertThat(formatted).doesNotContain("+0300");
    }
}
