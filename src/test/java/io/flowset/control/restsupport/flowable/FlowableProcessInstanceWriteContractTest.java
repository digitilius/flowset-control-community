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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FlowableProcessInstanceWriteContractTest {

    private final JsonMapper jsonMapper = new JsonMapper();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("POST start sends definition id, business key and variables without tenantId")
    void givenCreateRequest_whenCreateProcessInstance_thenPostJsonBodyAndResponseMapped() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            write(exchange, 201, """
                    {"id":"pi-1","businessKey":"BK-1","processDefinitionId":"invoice:3:abc","suspended":false,"tenantId":"tenant-a","startTime":"2026-01-01T12:00:00.000+0000"}
                    """);
        });

        FlowableProcessInstanceCreateRequest request = new FlowableProcessInstanceCreateRequest();
        request.setProcessDefinitionId("invoice:3:abc");
        request.setBusinessKey("BK-1");
        FlowableRestVariable variable = new FlowableRestVariable();
        variable.setName("amount");
        variable.setType("integer");
        variable.setValue(42);
        request.setVariables(List.of(variable));

        ResponseEntity<FlowableProcessInstance> response = client().createProcessInstance(request);

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/runtime/process-instances");
        Map<String, Object> payload = jsonMapper.readValue(body.get(), Map.class);
        assertThat(payload).containsOnlyKeys("processDefinitionId", "businessKey", "variables");
        assertThat(payload.get("processDefinitionId")).isEqualTo("invoice:3:abc");
        assertThat(payload.get("businessKey")).isEqualTo("BK-1");
        assertThat(payload).doesNotContainKey("tenantId");

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        FlowableProcessInstance instance = response.getBody();
        assertThat(instance).isNotNull();
        assertThat(instance.getId()).isEqualTo("pi-1");
        assertThat(instance.getBusinessKey()).isEqualTo("BK-1");
        assertThat(instance.getProcessDefinitionId()).isEqualTo("invoice:3:abc");
        assertThat(instance.getSuspended()).isFalse();
        assertThat(instance.getTenantId()).isEqualTo("tenant-a");
    }

    @ParameterizedTest
    @CsvSource({"suspend", "activate"})
    @DisplayName("PUT sends action only and decodes 200 process instance")
    void givenAction_whenUpdateProcessInstance_thenPutJsonBodyAndResponseMapped(String action) throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            write(exchange, 200, """
                    {"id":"pi-1","suspended":%s}
                    """.formatted("suspend".equals(action)));
        });

        FlowableProcessInstanceActionRequest request = new FlowableProcessInstanceActionRequest();
        request.setAction(action);

        ResponseEntity<FlowableProcessInstance> response = client().updateProcessInstance("pi-1", request);

        assertThat(method.get()).isEqualTo("PUT");
        assertThat(rawPath.get()).isEqualTo("/runtime/process-instances/pi-1");
        Map<String, Object> payload = jsonMapper.readValue(body.get(), Map.class);
        assertThat(payload).containsOnlyKeys("action");
        assertThat(payload.get("action")).isEqualTo(action);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getId()).isEqualTo("pi-1");
    }

    @ParameterizedTest
    @CsvSource({"activate,is already active", "suspend,is already suspended"})
    @DisplayName("PUT 409 target-state conflict body is decoded into Conflict RemoteProcessEngineException")
    void givenTargetStateConflict_whenUpdateProcessInstance_thenConflictDecoded(String action, String text)
            throws IOException {
        server = server((exchange, path) -> write(exchange, 409,
                "{\"message\":\"Conflict\",\"exception\":\"Process instance with id 'pi-1' " + text + "\"}"));
        FlowableProcessInstanceActionRequest request = new FlowableProcessInstanceActionRequest();
        request.setAction(action);

        assertThatThrownBy(() -> client().updateProcessInstance("pi-1", request))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Conflict");
                    assertThat(exception.getResponseMessage()).contains(text);
                });
    }

    @Test
    @DisplayName("DELETE sends optional deleteReason query parameter")
    void givenDeleteReason_whenDeleteProcessInstance_thenDeleteWithQuery() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            query.set(exchange.getRequestURI().getRawQuery());
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });

        ResponseEntity<Void> response = client().deleteProcessInstance("pi-1", "Cleanup");

        assertThat(method.get()).isEqualTo("DELETE");
        assertThat(rawPath.get()).isEqualTo("/runtime/process-instances/pi-1");
        assertThat(query.get()).contains("deleteReason=Cleanup");
        assertThat(response.getStatusCode().value()).isEqualTo(204);
    }

    @Test
    @DisplayName("DELETE 404 body is decoded as not-found RemoteProcessEngineException")
    void givenMissingInstance_whenDeleteProcessInstance_thenNotFoundDecoded() throws IOException {
        server = server((exchange, path) -> write(exchange, 404,
                "{\"message\":\"Not found\",\"exception\":\"Could not find a process instance with id 'missing'.\"}"));

        assertThatThrownBy(() -> client().deleteProcessInstance("missing", null))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Not found");
                    assertThat(exception.getResponseMessage())
                            .contains("Could not find a process instance with id 'missing'");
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
        write(exchange, status, body, "application/json");
    }

    private static void write(HttpExchange exchange, int status, String body, String contentType) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @FunctionalInterface
    private interface Responder {
        void respond(HttpExchange exchange, String path) throws IOException;
    }
}