/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.variable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FlowableVariableIdCodecTest {

    @ParameterizedTest
    @CsvSource({
            "task, task-1, simple, var-1",
            "execution, execution-1, name|with|pipes, var-2",
            "execution, execution/2, name/with/slashes, var/3",
            "process, process-1, имя_переменной_日本語, var-4",
            "process, , empty-scope, var-5",
            "task, task-1, , var-6"
    })
    @DisplayName("Encoded composite id round-trips and is URL/route safe")
    void givenFields_whenEncodeAndDecode_thenRoundTripAndSafeOutput(String scopeType, String scopeId,
                                                                     String name, String realId) {
        String encoded = FlowableVariableIdCodec.encode(scopeType, scopeId, name, realId);

        assertThat(FlowableVariableIdCodec.isComposite(encoded)).isTrue();
        assertThat(encoded).startsWith(FlowableVariableIdCodec.PREFIX);
        assertThat(encoded.substring(FlowableVariableIdCodec.PREFIX.length()))
                .matches("[A-Za-z0-9_.-]+")
                .doesNotContain("+", "/", "=");

        FlowableVariableIdCodec.FlowableVariableId decoded = FlowableVariableIdCodec.decode(encoded);

        assertThat(decoded).isNotNull();
        assertThat(decoded.scopeType()).isEqualTo(scopeType);
        assertThat(decoded.scopeId()).isEqualTo(scopeId != null ? scopeId : "");
        assertThat(decoded.name()).isEqualTo(name != null ? name : "");
        assertThat(decoded.realId()).isEqualTo(realId);
    }

    @Test
    @DisplayName("Plain ids are not composite and decode to null")
    void givenPlainId_whenDecode_thenNull() {
        assertThat(FlowableVariableIdCodec.isComposite("var-1")).isFalse();
        assertThat(FlowableVariableIdCodec.isComposite(null)).isFalse();
        assertThat(FlowableVariableIdCodec.decode("var-1")).isNull();
        assertThat(FlowableVariableIdCodec.decode(null)).isNull();
    }

    @Test
    @DisplayName("Malformed composite ids decode to null without throwing")
    void givenMalformedComposite_whenDecode_thenNull() {
        String field = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("x".getBytes(StandardCharsets.UTF_8));

        assertThat(FlowableVariableIdCodec.decode(FlowableVariableIdCodec.PREFIX)).isNull();
        assertThat(FlowableVariableIdCodec.decode(FlowableVariableIdCodec.PREFIX + field + "." + field)).isNull();
        assertThat(FlowableVariableIdCodec.decode(
                FlowableVariableIdCodec.PREFIX + field + "." + field + "." + field + "." + field + "." + field))
                .isNull();
        assertThat(FlowableVariableIdCodec.decode(
                FlowableVariableIdCodec.PREFIX + field + ".@@@." + field + "." + field)).isNull();
        assertThat(FlowableVariableIdCodec.decode(
                FlowableVariableIdCodec.PREFIX + decodeable("unknown") + "." + field + "." + field + "." + field))
                .isNull();
        assertThat(FlowableVariableIdCodec.decode(
                FlowableVariableIdCodec.PREFIX + decodeable("task") + "." + field + "." + field + "."))
                .isNull();
        assertThatThrownBy(() -> FlowableVariableIdCodec.encode("unknown", "x", "name", "id"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Real id with separator and padding characters survives round-trip")
    void givenSpecialRealId_whenEncode_thenRoundTrip() {
        String encoded = FlowableVariableIdCodec.encode("execution", "exec/1", "a|b", "real:id/=+");

        FlowableVariableIdCodec.FlowableVariableId decoded = FlowableVariableIdCodec.decode(encoded);

        assertThat(decoded).isNotNull();
        assertThat(decoded.scopeId()).isEqualTo("exec/1");
        assertThat(decoded.name()).isEqualTo("a|b");
        assertThat(decoded.realId()).isEqualTo("real:id/=+");
    }

    private static String decodeable(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
