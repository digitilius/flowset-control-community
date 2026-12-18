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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class FlowableDmnApiClientContractTest {

    private final JsonMapper jsonMapper = new JsonMapper();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("DMN engine info endpoint is reachable under /dmn-management/engine")
    void givenEngine_whenGetDmnEngineInfo_thenVersionReturned() throws IOException {
        server = server((exchange, path) -> {
            if ("GET".equals(exchange.getRequestMethod())
                    && FlowableDmnApiClient.PATH_DMN_ENGINE.equals(path)) {
                write(exchange, 200, """
                        {"name":"default","version":"8.0.0","resourceUrl":null,"exception":null}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableEngineInfo info = client().getDmnEngineInfo().getBody();

        assertThat(info).isNotNull();
        assertThat(info.getVersion()).isEqualTo("8.0.0");
    }

    @Test
    @DisplayName("Decision list sends filters and maps Flowable decision JSON including empty tenantId")
    void givenFilters_whenListDecisions_thenQueryParametersAndFieldsMapped() throws IOException {
        AtomicReference<String> query = new AtomicReference<>();
        server = server((exchange, path) -> {
            if ("GET".equals(exchange.getRequestMethod())
                    && FlowableDmnApiClient.PATH_DECISIONS.equals(path)) {
                query.set(exchange.getRequestURI().getRawQuery());
                write(exchange, 200, """
                        {"data":[{"id":"credit-check:1:abc","url":"http://localhost/dmn-api/dmn-repository/decisions/credit-check:1:abc","key":"credit-check","version":1,"name":"Credit check","category":"finance","deploymentId":"dep-dmn-1","resourceName":"credit-check.dmn","tenantId":"","decisionType":"decision_table"}],"total":1,"start":2,"size":10,"sort":"name","order":"desc"}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableDataResponse<FlowableDecision> response = client().listDecisions(
                "credit-check", "%cred%", null, "%check%", null, null, null, null,
                1, true, "dep-dmn-1", null, null, null, null,
                2, 10, "name", "desc").getBody();

        assertThat(query.get()).contains("key=credit-check");
        assertThat(query.get()).contains("keyLike=%25cred%25");
        assertThat(query.get()).contains("nameLike=%25check%25");
        assertThat(query.get()).contains("version=1");
        assertThat(query.get()).contains("latest=true");
        assertThat(query.get()).contains("deploymentId=dep-dmn-1");
        assertThat(query.get()).contains("start=2");
        assertThat(query.get()).contains("size=10");
        assertThat(response).isNotNull();
        assertThat(response.getTotal()).isEqualTo(1);
        FlowableDecision decision = response.getData().getFirst();
        assertThat(decision.getKey()).isEqualTo("credit-check");
        assertThat(decision.getVersion()).isEqualTo(1);
        assertThat(decision.getResourceName()).isEqualTo("credit-check.dmn");
        assertThat(decision.getTenantId()).isEmpty();
        assertThat(decision.getDecisionType()).isEqualTo("decision_table");
    }

    @Test
    @DisplayName("Decision DMN XML is returned as bytes from resourcedata")
    void givenDecision_whenGetResourceData_thenXmlBytesReturned() throws IOException {
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> acceptHeader = new AtomicReference<>();
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/"><decision id="credit-check"/></definitions>
                """;
        server = server((exchange, path) -> {
            rawPath.set(exchange.getRequestURI().getRawPath());
            acceptHeader.set(exchange.getRequestHeaders().getFirst("Accept"));
            write(exchange, 200, xml, MediaType.TEXT_XML_VALUE);
        });

        byte[] body = client().getDecisionResourceData("credit-check:1:abc").getBody();

        assertThat(rawPath.get()).contains("/dmn-repository/decisions/");
        assertThat(rawPath.get()).endsWith("/resourcedata");
        assertThat(acceptHeader.get()).isEqualTo(MediaType.ALL_VALUE);
        assertThat(new String(body, StandardCharsets.UTF_8)).isEqualTo(xml);
    }

    @Test
    @DisplayName("Decision resourcedata bytes are decoded regardless of response Content-Type")
    void givenJsonContentType_whenGetResourceData_thenXmlBytesReturned() throws IOException {
        String xml = "<definitions><decision id=\"x\"/></definitions>";
        server = server((exchange, path) -> write(exchange, 200, xml, MediaType.APPLICATION_JSON_VALUE));

        byte[] body = client().getDecisionResourceData("decision:1:xyz").getBody();

        assertThat(new String(body, StandardCharsets.UTF_8)).isEqualTo(xml);
    }

    @Test
    @DisplayName("DMN deployment create sends multipart file part")
    void givenDmnFile_whenCreateDeployment_thenMultipartPosted() throws IOException {
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<byte[]> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(exchange.getRequestBody().readAllBytes());
            if ("POST".equals(exchange.getRequestMethod())
                    && FlowableDmnApiClient.PATH_DEPLOYMENTS.equals(path)) {
                write(exchange, 201, """
                        {"id":"dep-dmn-1","name":"credit-check.dmn","deploymentTime":"2024-01-01T10:00:00Z","tenantId":""}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        ResponseEntity<FlowableDmnDeployment> response = client().createDeployment(
                new ByteArrayMultipartFile("credit-check.dmn", "<definitions/>".getBytes(StandardCharsets.UTF_8)),
                null);

        assertThat(contentType.get()).contains("multipart/form-data");
        assertThat(new String(body.get(), StandardCharsets.ISO_8859_1)).contains("credit-check.dmn");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getId()).isEqualTo("dep-dmn-1");
        assertThat(response.getBody().getTenantId()).isEmpty();
    }

    @Test
    @DisplayName("Historic decision execution audit JSON deserializes rule execution conclusion ids")
    void givenAuditData_whenGetAuditData_thenRuleExecutionsMapped() throws IOException {
        server = server((exchange, path) -> {
            if (path.endsWith("/auditdata")) {
                write(exchange, 200, """
                        {"inputVariables":{"score":750},"inputVariableTypes":{"score":"number"},"decisionResult":[{"approved":true}],"decisionResultTypes":{"approved":"boolean"},"ruleExecutions":{"1":{"valid":true,"conditionResults":[{"id":"c1","result":true}],"conclusionResults":[{"id":"outputEntry-1","result":true}]}},"hitPolicy":"UNIQUE","failed":false}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableDecisionAuditData audit = client().getHistoricDecisionExecutionAuditData("exec-1").getBody();

        assertThat(audit.getInputVariables()).containsEntry("score", 750);
        assertThat(audit.getInputVariableTypes()).containsEntry("score", "number");
        assertThat(audit.getDecisionResult()).hasSize(1);
        assertThat(audit.getRuleExecutions()).containsKey("1");
        assertThat(audit.getRuleExecutions().get("1").getConclusionResults()).anySatisfy(result ->
                assertThat(result.getId()).isEqualTo("outputEntry-1"));
    }

    private FlowableDmnApiClient client() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        RequestInterceptor basic = template -> template.header("Authorization", "Basic "
                + Base64.getEncoder().encodeToString("admin:test".getBytes(StandardCharsets.UTF_8)));
        RequestInterceptor interceptors = template -> {
            basic.apply(template);
            new FlowableDmnResourceAcceptInterceptor().apply(template);
        };
        ObjectProvider<FeignHttpMessageConverters> converters = new ObjectProvider<>() {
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
                    if (type == String.class) {
                        return new String(response.body().asInputStream().readAllBytes(), StandardCharsets.UTF_8);
                    }
                    return jsonMapper.readValue(response.body().asInputStream(), jsonMapper.constructType(type));
                }))
                .errorDecoder(new FlowableFeignErrorDecoder())
                .client(new Client.Default(null, null))
                .requestInterceptor(interceptors)
                .target(FlowableDmnApiClient.class, url);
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
        write(exchange, status, body, MediaType.APPLICATION_JSON_VALUE);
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