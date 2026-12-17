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
}
