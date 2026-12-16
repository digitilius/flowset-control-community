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
import org.springframework.cloud.openfeign.support.ResponseEntityDecoder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.support.SpringMvcContract;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class FlowableProcessApiClientContractTest {

    private final JsonMapper jsonMapper = new JsonMapper();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Engine info is requested at /management/engine with Basic auth")
    void givenAdmin_whenGetEngineInfo_thenManagementPathAndVersion() throws IOException {
        AtomicReference<String> authorization = new AtomicReference<>();
        server = server((exchange, path) -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            if ("GET".equals(exchange.getRequestMethod()) && "/management/engine".equals(path)) {
                write(exchange, 200, "{\"name\":\"default\",\"version\":\"8.0.0\"}");
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\",\"exception\":\"no such path\"}");
        });

        FlowableEngineInfo info = client().getEngineInfo().getBody();

        assertThat(info).isNotNull();
        assertThat(info.getVersion()).isEqualTo("8.0.0");
        assertThat(authorization.get()).isEqualTo("Basic " + Base64.getEncoder()
                .encodeToString("admin:admin-dev-password".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("Deployment page sends an explicit size and one sort")
    void givenPage_whenListDeployments_thenStartSizeSortOrder() throws IOException {
        AtomicReference<String> query = new AtomicReference<>();
        server = server((exchange, path) -> {
            query.set(exchange.getRequestURI().getRawQuery());
            if ("/repository/deployments".equals(path)) {
                write(exchange, 200, """
                        {"data":[{"id":"d1","deploymentTime":"2010-10-13T14:54:26.750+0000"}],"total":1,"start":0,"size":1}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableDataResponse<FlowableDeployment> page = client().listDeployments(0, 1, "deploymentTime", "desc").getBody();

        assertThat(query.get()).contains("start=0", "size=1", "sort=deploymentTime", "order=desc");
        assertThat(page).isNotNull();
        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getData()).hasSize(1);
        assertThat(page.getData().get(0).getDeploymentTime()).isEqualTo("2010-10-13T14:54:26.750+0000");
    }

    private FlowableProcessApiClient client() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        RequestInterceptor basic = template -> template.header("Authorization", "Basic " + Base64.getEncoder()
                .encodeToString("admin:admin-dev-password".getBytes(StandardCharsets.UTF_8)));
        return Feign.builder()
                .contract(new SpringMvcContract())
                .encoder((object, bodyType, template) -> {
                })
                .decoder(new ResponseEntityDecoder((response, type) ->
                        jsonMapper.readValue(response.body().asInputStream(), jsonMapper.constructType(type))))
                .errorDecoder(new FlowableFeignErrorDecoder())
                .client(new Client.Default(null, null))
                .requestInterceptor(basic)
                .target(FlowableProcessApiClient.class, url);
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
