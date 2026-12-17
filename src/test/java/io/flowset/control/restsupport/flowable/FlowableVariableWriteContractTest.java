/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import feign.Client;
import feign.Feign;
import feign.RequestInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.openfeign.support.FeignHttpMessageConverters;
import org.springframework.cloud.openfeign.support.ResponseEntityDecoder;
import org.springframework.cloud.openfeign.support.SpringEncoder;
import org.springframework.cloud.openfeign.support.SpringMvcContract;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class FlowableVariableWriteContractTest {

    private final JsonMapper jsonMapper = new JsonMapper();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("PUT upserts execution variables as JSON array with scope local")
    void givenLocalVariable_whenUpsertExecutionVariables_thenPutJsonArrayWithScope() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            writeNoContent(exchange);
        });

        FlowableRestVariable variable = new FlowableRestVariable();
        variable.setName("amount");
        variable.setType("integer");
        variable.setValue(42);
        variable.setScope("local");

        ResponseEntity<Void> response = client().upsertExecutionVariables("exec-1", List.of(variable));

        assertThat(method.get()).isEqualTo("PUT");
        assertThat(rawPath.get()).isEqualTo("/runtime/executions/exec-1/variables");
        List<Map<String, Object>> payload = jsonMapper.readValue(body.get(), List.class);
        assertThat(payload).hasSize(1);
        assertThat(payload.getFirst()).containsEntry("name", "amount");
        assertThat(payload.getFirst()).containsEntry("scope", "local");
        assertThat(response.getStatusCode().value()).isEqualTo(204);
    }

    @Test
    @DisplayName("DELETE execution variable sends scope local query parameter")
    void givenLocalVariable_whenDeleteExecutionVariable_thenDeleteWithScopeQuery() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> rawQuery = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            rawQuery.set(exchange.getRequestURI().getRawQuery());
            writeNoContent(exchange);
        });

        ResponseEntity<Void> response = client().deleteExecutionVariable("exec-2", "tmp", "local");

        assertThat(method.get()).isEqualTo("DELETE");
        assertThat(rawPath.get()).isEqualTo("/runtime/executions/exec-2/variables/tmp");
        assertThat(decodeQuery(rawQuery.get())).containsEntry("scope", "local");
        assertThat(response.getStatusCode().value()).isEqualTo(204);
    }

    @Test
    @DisplayName("POST creates execution binary variable with multipart name, type, scope and file parts")
    void givenBinaryFile_whenCreateExecutionBinaryVariable_thenMultipartWireFormat() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<byte[]> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(exchange.getRequestBody().readAllBytes());
            write(exchange, 201, """
                    {"name":"blob","scope":"local","type":"binary","value":null}
                    """);
        });
        byte[] content = new byte[]{1, 2, 3, 9};

        ResponseEntity<FlowableRestVariable> response = client().createExecutionBinaryVariable(
                "exec-bin", "blob", "binary", "local", new ByteArrayMultipartFile("blob.dat", content));

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/runtime/executions/exec-bin/variables");
        String requestContentType = contentType.get();
        assertThat(requestContentType).startsWith("multipart/form-data").contains("boundary=");

        Map<String, MultipartPart> parts = parseMultipart(body.get(), requestContentType);
        assertThat(parts).containsKeys("name", "type", "scope", ByteArrayMultipartFile.PART_NAME);
        assertThat(parts.get("name").contentAsString()).isEqualTo("blob");
        assertThat(parts.get("type").contentAsString()).isEqualTo("binary");
        assertThat(parts.get("scope").contentAsString()).isEqualTo("local");
        MultipartPart filePart = parts.get(ByteArrayMultipartFile.PART_NAME);
        assertThat(filePart.headers()).contains("name=\"file\"")
                .contains("filename=\"blob.dat\"");
        assertThat(filePart.content()).containsExactly(content);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getName()).isEqualTo("blob");
        assertThat(response.getBody().getScope()).isEqualTo("local");
    }

    private FlowableProcessApiClient client() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        RequestInterceptor basic = template -> template.header("Authorization", "Basic " + Base64.getEncoder()
                .encodeToString("admin:admin-dev-password".getBytes(StandardCharsets.UTF_8)));
        FeignHttpMessageConverters messageConverters = new FeignHttpMessageConverters(
                emptyProvider(), emptyProvider());
        ObjectProvider<FeignHttpMessageConverters> converters = new ObjectProvider<>() {
            @Override
            public FeignHttpMessageConverters getObject() {
                return messageConverters;
            }

            @Override
            public FeignHttpMessageConverters getIfAvailable() {
                return messageConverters;
            }
        };
        return Feign.builder()
                .contract(new SpringMvcContract())
                .encoder(new SpringEncoder(converters))
                .decoder(new ResponseEntityDecoder((response, type) -> {
                    if (response.body() == null || type == Void.class) {
                        return null;
                    }
                    if (type == byte[].class) {
                        return response.body().asInputStream().readAllBytes();
                    }
                    return jsonMapper.readValue(response.body().asInputStream(), jsonMapper.constructType(type));
                }))
                .errorDecoder(new FlowableFeignErrorDecoder())
                .client(new Client.Default(null, null))
                .requestInterceptor(basic)
                .target(FlowableProcessApiClient.class, url);
    }

    private static <T> ObjectProvider<T> emptyProvider() {
        return new ObjectProvider<>() {
            @Override
            public T getObject() {
                throw new IllegalStateException("No bean available");
            }

            @Override
            public T getIfAvailable() {
                return null;
            }

            @Override
            public Iterator<T> iterator() {
                return Collections.emptyIterator();
            }

            @Override
            public Stream<T> stream() {
                return Stream.empty();
            }

            @Override
            public Stream<T> orderedStream() {
                return Stream.empty();
            }
        };
    }

    private HttpServer server(Responder responder) throws IOException {
        HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext("/", exchange -> {
            try {
                responder.respond(exchange, exchange.getRequestURI().getPath());
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
        httpServer.start();
        return httpServer;
    }

    private static Map<String, MultipartPart> parseMultipart(byte[] body, String contentType) {
        String boundary = boundary(contentType);
        String raw = new String(body, StandardCharsets.ISO_8859_1);
        String delimiter = "--" + boundary;
        Map<String, MultipartPart> parts = new LinkedHashMap<>();
        int index = raw.indexOf(delimiter);
        while (index >= 0) {
            int next = raw.indexOf(delimiter, index + delimiter.length());
            if (next < 0) {
                break;
            }
            String section = raw.substring(index + delimiter.length(), next);
            if (section.startsWith("--")) {
                break;
            }
            int headersEnd = section.indexOf("\r\n\r\n");
            if (headersEnd < 0) {
                break;
            }
            String headers = section.substring(section.startsWith("\r\n") ? 2 : 0, headersEnd);
            int contentStart = headersEnd + 4;
            String contentSection = section.substring(contentStart);
            if (contentSection.endsWith("\r\n")) {
                contentSection = contentSection.substring(0, contentSection.length() - 2);
            }
            String partName = partName(headers);
            byte[] content = contentSection.getBytes(StandardCharsets.ISO_8859_1);
            parts.put(partName, new MultipartPart(headers, content));
            index = next;
        }
        return parts;
    }

    private static String partName(String headers) {
        for (String line : headers.split("\r\n")) {
            if (line.contains("name=\"")) {
                int start = line.indexOf("name=\"") + "name=\"".length();
                int end = line.indexOf('"', start);
                return line.substring(start, end);
            }
        }
        throw new AssertionError("No part name in headers: " + headers);
    }

    private static String boundary(String contentType) {
        for (String token : contentType.split(";")) {
            String trimmed = token.trim();
            if (trimmed.startsWith("boundary=")) {
                String value = trimmed.substring("boundary=".length());
                if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                    value = value.substring(1, value.length() - 1);
                }
                return value;
            }
        }
        throw new AssertionError("No boundary in Content-Type: " + contentType);
    }

    private static Map<String, String> decodeQuery(String rawQuery) {
        Map<String, String> result = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return result;
        }
        for (String pair : rawQuery.split("&")) {
            int separator = pair.indexOf('=');
            String name = separator >= 0 ? pair.substring(0, separator) : pair;
            String value = separator >= 0 ? pair.substring(separator + 1) : "";
            result.put(URLDecoder.decode(name, StandardCharsets.UTF_8),
                    URLDecoder.decode(value, StandardCharsets.UTF_8));
        }
        return result;
    }

    private static void write(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static void writeNoContent(HttpExchange exchange) throws IOException {
        exchange.sendResponseHeaders(204, -1);
        exchange.close();
    }

    @FunctionalInterface
    private interface Responder {
        void respond(HttpExchange exchange, String path) throws IOException;
    }

    private record MultipartPart(String headers, byte[] content) {

        String contentAsString() {
            return new String(content, StandardCharsets.UTF_8);
        }
    }
}