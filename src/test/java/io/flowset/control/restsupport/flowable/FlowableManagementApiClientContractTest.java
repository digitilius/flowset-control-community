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
import org.springframework.cloud.openfeign.support.ResponseEntityDecoder;
import org.springframework.cloud.openfeign.support.SpringMvcContract;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class FlowableManagementApiClientContractTest {

    private final JsonMapper jsonMapper = new JsonMapper();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Executable jobs list sends start, size, sort and order")
    void givenPage_whenListExecutableJobs_thenQueryParameters() throws IOException {
        AtomicReference<String> query = new AtomicReference<>();
        server = server((exchange, path) -> {
            query.set(exchange.getRequestURI().getRawQuery());
            if ("GET".equals(exchange.getRequestMethod())
                    && FlowableManagementApiClient.PATH_EXECUTABLE_JOBS.equals(path)) {
                write(exchange, 200, """
                        {"data":[],"total":0,"start":5,"size":25}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        client().listExecutableJobs(null, null, null, null, null, null, null, null, null, null, null, null,
                5, 25, "dueDate", "desc");

        assertThat(query.get()).isEqualTo("start=5&size=25&sort=dueDate&order=desc");
    }

    @Test
    @DisplayName("Deadletter move posts JSON action body")
    void givenDeadletterJob_whenMove_thenActionBody() throws IOException {
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            if ("POST".equals(exchange.getRequestMethod())
                    && "/management/deadletter-jobs/job-9".equals(path)) {
                body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableJobActionRequest request = new FlowableJobActionRequest();
        request.setAction("move");
        client().moveDeadletterJob("job-9", request);

        assertThat(body.get()).contains("\"action\":\"move\"");
    }

    @Test
    @DisplayName("Exception stacktrace endpoint returns plain text")
    void givenJob_whenStacktrace_thenTextPlain() throws IOException {
        server = server((exchange, path) -> {
            if ("GET".equals(exchange.getRequestMethod())
                    && "/management/jobs/job-1/exception-stacktrace".equals(path)) {
                write(exchange, 200, "java.lang.RuntimeException: failed", MediaType.TEXT_PLAIN_VALUE);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        String stacktrace = client().getExecutableJobExceptionStacktrace("job-1").getBody();

        assertThat(stacktrace).isEqualTo("java.lang.RuntimeException: failed");
    }

    private FlowableManagementApiClient client() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        RequestInterceptor basic = template -> template.header("Authorization", "Basic "
                + Base64.getEncoder().encodeToString("admin:test".getBytes(StandardCharsets.UTF_8)));
        return Feign.builder()
                .contract(new SpringMvcContract())
                .encoder((object, bodyType, template) -> {
                    if (object == null) {
                        return;
                    }
                    template.body(jsonMapper.writeValueAsBytes(object), StandardCharsets.UTF_8);
                    template.header("Content-Type", "application/json");
                })
                .decoder(new ResponseEntityDecoder((response, type) -> {
                    if (response.body() == null || type == Void.class) {
                        return null;
                    }
                    if (type == String.class) {
                        return new String(response.body().asInputStream().readAllBytes(), StandardCharsets.UTF_8);
                    }
                    return jsonMapper.readValue(response.body().asInputStream(), jsonMapper.constructType(type));
                }))
                .errorDecoder(new FlowableFeignErrorDecoder())
                .client(new Client.Default(null, null))
                .requestInterceptor(basic)
                .target(FlowableManagementApiClient.class, url);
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