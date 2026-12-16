/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.service.variable;

import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Encodes and decodes the composite {@code VariableInstanceData.id}.
 * <p>
 * Flowable exposes no single variable-instance read endpoint and has no id filter, so the runtime detail lookup needs
 * the variable scope, name and real id from the grid row id. The id has the form
 * {@code flwvar_<scopeType>.<scopeId>.<name>.<realId>}, where every field is UTF-8 encoded with URL-safe Base64
 * without padding and {@code .} separates the fields. The scope type is {@code task} when a task id is present,
 * {@code execution} when an execution id is present, otherwise {@code process}; the scope id is the corresponding
 * task, execution or process instance id (empty when absent). The real id is the Flowable variable instance id, which
 * stays in {@code VariableInstanceData.variableInstanceId}.
 * <p>
 * The encoding is URL/route safe: the only characters are {@code [A-Za-z0-9_-]}, the {@code flwvar_} prefix and
 * {@code .} separators. Decoding returns {@code null} for any malformed composite id and never throws.
 */
public final class FlowableVariableIdCodec {

    public static final String PREFIX = "flwvar_";
    public static final String SCOPE_TASK = "task";
    public static final String SCOPE_EXECUTION = "execution";
    public static final String SCOPE_PROCESS = "process";

    private static final String SEPARATOR = ".";
    private static final Pattern SEPARATOR_PATTERN = Pattern.compile(Pattern.quote(SEPARATOR));
    private static final Set<String> SCOPE_TYPES = Set.of(SCOPE_TASK, SCOPE_EXECUTION, SCOPE_PROCESS);
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private FlowableVariableIdCodec() {
    }

    /**
     * @return {@code true} if the id starts with the reserved composite prefix; it may still be malformed
     */
    public static boolean isComposite(@Nullable String id) {
        return id != null && id.startsWith(PREFIX);
    }

    /**
     * Encodes the composite variable id.
     *
     * @param scopeType one of {@code task}, {@code execution}, {@code process}
     * @param scopeId   task, execution or process instance id, {@code null} for an empty scope id
     * @param name      variable name, {@code null} for an empty name
     * @param realId    the real Flowable variable instance id
     * @return URL/route-safe composite id
     */
    public static String encode(String scopeType, @Nullable String scopeId, @Nullable String name, @Nullable String realId) {
        if (!SCOPE_TYPES.contains(scopeType)) {
            throw new IllegalArgumentException("Unsupported variable scope type: " + scopeType);
        }
        return PREFIX
                + encodeField(scopeType)
                + SEPARATOR
                + encodeField(scopeId != null ? scopeId : "")
                + SEPARATOR
                + encodeField(name != null ? name : "")
                + SEPARATOR
                + encodeField(realId != null ? realId : "");
    }

    /**
     * Decodes a composite id.
     *
     * @param id a composite or plain id
     * @return decoded fields, or {@code null} when the id is not a composite id or is malformed
     */
    @Nullable
    public static FlowableVariableId decode(@Nullable String id) {
        if (!isComposite(id)) {
            return null;
        }
        String payload = id.substring(PREFIX.length());
        String[] parts = SEPARATOR_PATTERN.split(payload, -1);
        if (parts.length != 4) {
            return null;
        }
        try {
            String scopeType = decodeField(parts[0]);
            String scopeId = decodeField(parts[1]);
            String name = decodeField(parts[2]);
            String realId = decodeField(parts[3]);
            if (!SCOPE_TYPES.contains(scopeType) || StringUtils.isBlank(realId)) {
                return null;
            }
            return new FlowableVariableId(scopeType, scopeId, name, realId);
        } catch (CharacterCodingException | IllegalArgumentException e) {
            return null;
        }
    }

    private static String encodeField(String value) {
        return ENCODER.encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeField(String value) throws CharacterCodingException {
        byte[] bytes = DECODER.decode(value);
        return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString();
    }

    /**
     * Decoded composite variable id.
     *
     * @param scopeType {@code task}, {@code execution} or {@code process}
     * @param scopeId   task, execution or process instance id, empty when absent
     * @param name      variable name, empty when absent
     * @param realId    the real Flowable variable instance id
     */
    public record FlowableVariableId(String scopeType, String scopeId, String name, String realId) {
    }
}
