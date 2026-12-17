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
import io.flowset.control.exception.RemoteProcessEngineException;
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
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FlowableUserTaskWriteContractTest {

    private final JsonMapper jsonMapper = new JsonMapper();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("PUT sets assignee on runtime task")
    void givenAssignee_whenUpdateTask_thenPutJsonBodyAndResponseMapped() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            write(exchange, 200, """
                    {"id":"task-1","assignee":"manager","name":"Approve"}
                    """);
        });

        FlowableTaskUpdateRequest request = new FlowableTaskUpdateRequest();
        request.setAssignee("manager");

        ResponseEntity<FlowableTask> response = client().updateTask("task-1", request);

        assertThat(method.get()).isEqualTo("PUT");
        assertThat(rawPath.get()).isEqualTo("/runtime/tasks/task-1");
        Map<String, Object> payload = jsonMapper.readValue(body.get(), Map.class);
        assertThat(payload).containsOnlyKeys("assignee");
        assertThat(payload.get("assignee")).isEqualTo("manager");
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getId()).isEqualTo("task-1");
        assertThat(response.getBody().getAssignee()).isEqualTo("manager");
    }

    @Test
    @DisplayName("PUT unassign serializes assignee null explicitly")
    void givenNullAssignee_whenUpdateTask_thenAssigneeNullInJson() throws IOException {
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            write(exchange, 200, "{\"id\":\"task-2\",\"assignee\":null}");
        });

        FlowableTaskUpdateRequest request = new FlowableTaskUpdateRequest();
        request.setAssignee(null);

        client().updateTask("task-2", request);

        assertThat(body.get()).contains("\"assignee\":null");
        Map<String, Object> payload = jsonMapper.readValue(body.get(), Map.class);
        assertThat(payload).containsEntry("assignee", null);
    }

    @Test
    @DisplayName("POST complete sends action and variables")
    void givenVariables_whenExecuteComplete_thenPostJsonBody() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });

        FlowableRestVariable variable = new FlowableRestVariable();
        variable.setName("approved");
        variable.setType("boolean");
        variable.setValue(true);

        FlowableTaskActionRequest request = new FlowableTaskActionRequest();
        request.setAction("complete");
        request.setVariables(List.of(variable));

        ResponseEntity<Void> response = client().executeTaskAction("task-3", request);

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/runtime/tasks/task-3");
        Map<String, Object> payload = jsonMapper.readValue(body.get(), Map.class);
        assertThat(payload.get("action")).isEqualTo("complete");
        assertThat(payload.get("variables")).isInstanceOf(List.class);
        List<?> variables = (List<?>) payload.get("variables");
        assertThat(variables).hasSize(1);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
    }

    @Test
    @DisplayName("POST complete without variables sends action only")
    void givenNoVariables_whenExecuteComplete_thenPostActionOnly() throws IOException {
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });

        FlowableTaskActionRequest request = new FlowableTaskActionRequest();
        request.setAction("complete");

        client().executeTaskAction("task-4", request);

        Map<String, Object> payload = jsonMapper.readValue(body.get(), Map.class);
        assertThat(payload).containsOnlyKeys("action");
        assertThat(payload.get("action")).isEqualTo("complete");
    }

    @Test
    @DisplayName("PUT 404 body is decoded as not-found RemoteProcessEngineException")
    void givenMissingTask_whenUpdateTask_thenNotFoundDecoded() throws IOException {
        server = server((exchange, path) -> write(exchange, 404,
                "{\"message\":\"Not found\",\"exception\":\"Could not find a task with id 'missing'.\"}"));

        FlowableTaskUpdateRequest request = new FlowableTaskUpdateRequest();
        request.setAssignee("x");

        assertThatThrownBy(() -> client().updateTask("missing", request))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Not found");
                    assertThat(exception.getResponseMessage()).contains("Could not find a task with id 'missing'");
                });
    }

    @Test
    @DisplayName("POST complete 404 body is decoded as not-found RemoteProcessEngineException")
    void givenMissingTask_whenExecuteComplete_thenNotFoundDecoded() throws IOException {
        server = server((exchange, path) -> write(exchange, 404,
                "{\"message\":\"Not found\",\"exception\":\"Could not find a task with id 'gone'.\"}"));

        FlowableTaskActionRequest request = new FlowableTaskActionRequest();
        request.setAction("complete");

        assertThatThrownBy(() -> client().executeTaskAction("gone", request))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Not found");
                    assertThat(exception.getResponseMessage()).contains("Could not find a task with id 'gone'");
                });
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
                    if (type == String.class) {
                        return new String(response.body().asInputStream().readAllBytes(), StandardCharsets.UTF_8);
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

    private static void write(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @FunctionalInterface
    private interface Responder {
        void respond(HttpExchange exchange, String path) throws IOException;
    }
}