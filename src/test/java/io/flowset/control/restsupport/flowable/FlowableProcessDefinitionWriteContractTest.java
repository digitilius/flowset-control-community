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

class FlowableProcessDefinitionWriteContractTest {

    private final JsonMapper jsonMapper = new JsonMapper();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @ParameterizedTest
    @CsvSource({"activate,true", "activate,false", "suspend,true", "suspend,false"})
    @DisplayName("PUT sends action and includeProcessInstances without date and decodes 200 definition")
    void givenActionAndIncludeFlag_whenUpdateProcessDefinition_thenPutJsonBodyAndResponseMapped(
            String action, boolean include) throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            write(exchange, 200, """
                    {"id":"invoice:1:4","key":"invoice","version":1,"name":"Invoice","tenantId":"tenant-a","deploymentId":"dep-1","suspended":true}
                    """);
        });

        FlowableProcessDefinitionActionRequest request = new FlowableProcessDefinitionActionRequest();
        request.setAction(action);
        request.setIncludeProcessInstances(include);

        ResponseEntity<FlowableProcessDefinition> response = client().updateProcessDefinition("invoice:1:4", request);

        assertThat(method.get()).isEqualTo("PUT");
        assertThat(rawPath.get()).isIn(
                "/repository/process-definitions/invoice:1:4",
                "/repository/process-definitions/invoice%3A1%3A4");
        assertThat(rawPath.get()).doesNotContain("%253A");
        assertThat(contentType.get()).contains("application/json");
        Map<String, Object> payload = jsonMapper.readValue(body.get(), Map.class);
        assertThat(payload).containsOnlyKeys("action", "includeProcessInstances");
        assertThat(payload.get("action")).isEqualTo(action);
        assertThat(payload.get("includeProcessInstances")).isEqualTo(include);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        FlowableProcessDefinition definition = response.getBody();
        assertThat(definition).isNotNull();
        assertThat(definition.getId()).isEqualTo("invoice:1:4");
        assertThat(definition.getKey()).isEqualTo("invoice");
        assertThat(definition.getVersion()).isEqualTo(1);
        assertThat(definition.getName()).isEqualTo("Invoice");
        assertThat(definition.getTenantId()).isEqualTo("tenant-a");
        assertThat(definition.getDeploymentId()).isEqualTo("dep-1");
        assertThat(definition.getSuspended()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"activate,is already active", "suspend,is already suspended"})
    @DisplayName("PUT 409 target-state conflict body is decoded into Conflict RemoteProcessEngineException")
    void givenTargetStateConflict_whenUpdateProcessDefinition_thenConflictDecoded(String action, String text)
            throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            write(exchange, 409,
                    "{\"message\":\"Conflict\",\"exception\":\"Process definition with id 'x' " + text + "\"}");
        });
        FlowableProcessDefinitionActionRequest request = new FlowableProcessDefinitionActionRequest();
        request.setAction(action);
        request.setIncludeProcessInstances(true);

        assertThatThrownBy(() -> client().updateProcessDefinition("invoice:1:4", request))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Conflict");
                    assertThat(exception.getResponseMessage()).contains(text);
                });
        assertThat(method.get()).isEqualTo("PUT");
        assertThat(rawPath.get()).isIn(
                "/repository/process-definitions/invoice:1:4",
                "/repository/process-definitions/invoice%3A1%3A4");
    }

    @Test
    @DisplayName("PUT 404 body is decoded as not-found RemoteProcessEngineException")
    void givenMissingDefinition_whenUpdateProcessDefinition_thenNotFoundDecoded() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            write(exchange, 404, "{\"message\":\"Not found\",\"exception\":\"Could not find a process definition with id 'missing'.\"}");
        });
        FlowableProcessDefinitionActionRequest request = new FlowableProcessDefinitionActionRequest();
        request.setAction("suspend");
        request.setIncludeProcessInstances(false);

        assertThatThrownBy(() -> client().updateProcessDefinition("missing", request))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Not found");
                    assertThat(exception.getResponseMessage())
                            .contains("Could not find a process definition with id 'missing'");
                });
        assertThat(method.get()).isEqualTo("PUT");
        assertThat(rawPath.get()).isEqualTo("/repository/process-definitions/missing");
    }

    @Test
    @DisplayName("GET by key sends key, tenantId, size=500 and paging start on subsequent request")
    void givenByKeyPages_whenListProcessDefinitions_thenKeyTenantAndSizeSentForEachPage() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        List<String> queries = Collections.synchronizedList(new ArrayList<>());
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            String query = exchange.getRequestURI().getRawQuery();
            queries.add(query);
            if (query != null && query.contains("start=0")) {
                write(exchange, 200, """
                        {"data":[{"id":"invoice:1:1","key":"invoice","version":1,"tenantId":"tenant-a","deploymentId":"dep-1","suspended":false}],"total":501,"start":0,"size":500}
                        """);
                return;
            }
            write(exchange, 200, "{\"data\":[],\"total\":501,\"start\":500,\"size\":0}");
        });

        FlowableDataResponse<FlowableProcessDefinition> firstPage = client().listProcessDefinitions(
                0, 500, null, null, "invoice", null, null, null, null, null, null, "tenant-a").getBody();
        FlowableDataResponse<FlowableProcessDefinition> secondPage = client().listProcessDefinitions(
                500, 500, null, null, "invoice", null, null, null, null, null, null, "tenant-a").getBody();

        assertThat(method.get()).isEqualTo("GET");
        assertThat(rawPath.get()).isEqualTo("/repository/process-definitions");
        assertThat(queries).hasSize(2);
        assertThat(queries.get(0)).contains("start=0", "size=500", "key=invoice", "tenantId=tenant-a")
                .doesNotContain("latest=");
        assertThat(queries.get(1)).contains("start=500", "size=500", "key=invoice", "tenantId=tenant-a")
                .doesNotContain("latest=");
        assertThat(firstPage).isNotNull();
        assertThat(firstPage.getTotal()).isEqualTo(501);
        assertThat(firstPage.getData()).hasSize(1);
        assertThat(firstPage.getData().getFirst().getId()).isEqualTo("invoice:1:1");
        assertThat(secondPage).isNotNull();
        assertThat(secondPage.getData()).isEmpty();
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
        HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 26);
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
