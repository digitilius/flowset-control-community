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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    @Test
    @DisplayName("Process definition page sends filters, explicit paging and one sort")
    void givenProcessDefinitionQuery_whenListProcessDefinitions_thenQueryEncodedAndResponseMapped() throws IOException {
        AtomicReference<String> query = new AtomicReference<>();
        server = server((exchange, path) -> {
            query.set(exchange.getRequestURI().getRawQuery());
            if ("/repository/process-definitions".equals(path)) {
                write(exchange, 200, """
                        {"data":[{"id":"invoice:3:abc","url":"http://localhost/process-api/repository/process-definitions/invoice:3:abc","key":"invoice","version":3,"name":"Invoice approval","description":"Approves invoices","tenantId":"tenant-a","deploymentId":"dep-1","deploymentUrl":"http://localhost/process-api/repository/deployments/dep-1","resource":"http://localhost/process-api/repository/deployments/dep-1/resources/invoice.bpmn","diagramResource":"http://localhost/process-api/repository/deployments/dep-1/resources/invoice.png","category":"finance","graphicalNotationDefined":true,"suspended":false,"startFormDefined":true}],"total":42,"start":2,"sort":"version","order":"desc","size":1}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableDataResponse<FlowableProcessDefinition> page = client().listProcessDefinitions(
                2, 25, "version", "desc", "invoice", "%inv%", "%Approval%", 3,
                "dep-1", false, true, "tenant-a").getBody();

        assertThat(query.get()).contains("start=2", "size=25", "sort=version", "order=desc",
                "key=invoice", "keyLike=%25inv%25", "nameLike=%25Approval%25", "version=3",
                "deploymentId=dep-1", "suspended=false", "latest=true", "tenantId=tenant-a");
        assertThat(page).isNotNull();
        assertThat(page.getTotal()).isEqualTo(42);
        assertThat(page.getData()).hasSize(1);
        FlowableProcessDefinition definition = page.getData().getFirst();
        assertThat(definition.getId()).isEqualTo("invoice:3:abc");
        assertThat(definition.getKey()).isEqualTo("invoice");
        assertThat(definition.getVersion()).isEqualTo(3);
        assertThat(definition.getName()).isEqualTo("Invoice approval");
        assertThat(definition.getDescription()).isEqualTo("Approves invoices");
        assertThat(definition.getTenantId()).isEqualTo("tenant-a");
        assertThat(definition.getDeploymentId()).isEqualTo("dep-1");
        assertThat(definition.getDeploymentUrl()).endsWith("/repository/deployments/dep-1");
        assertThat(definition.getResource()).endsWith("/resources/invoice.bpmn");
        assertThat(definition.getDiagramResource()).endsWith("/resources/invoice.png");
        assertThat(definition.getCategory()).isEqualTo("finance");
        assertThat(definition.getGraphicalNotationDefined()).isTrue();
        assertThat(definition.getSuspended()).isFalse();
        assertThat(definition.getStartFormDefined()).isTrue();
    }

    @Test
    @DisplayName("Null optional process definition parameters are omitted")
    void givenOptionalParametersAbsent_whenListProcessDefinitions_thenParametersOmitted() throws IOException {
        AtomicReference<String> query = new AtomicReference<>();
        server = server((exchange, path) -> {
            query.set(exchange.getRequestURI().getRawQuery());
            write(exchange, 200, "{\"data\":[],\"total\":0,\"start\":0,\"size\":0}");
        });

        client().listProcessDefinitions(0, 1, null, null, null, null, null, null,
                null, null, null, null);

        assertThat(query.get()).contains("start=0", "size=1")
                .doesNotContain("sort=", "order=", "key=", "keyLike=", "nameLike=", "version=",
                        "deploymentId=", "suspended=", "latest=", "tenantId=");
    }

    @Test
    @DisplayName("A colon-containing process definition id remains one encoded path segment")
    void givenColonContainingId_whenGetProcessDefinition_thenSingleEncodedPathSegmentUsed() throws IOException {
        AtomicReference<String> rawPath = new AtomicReference<>();
        server = server((exchange, path) -> {
            rawPath.set(exchange.getRequestURI().getRawPath());
            write(exchange, 200, "{\"id\":\"invoice:1:abc\",\"key\":\"invoice\",\"version\":1}");
        });

        FlowableProcessDefinition definition = client().getProcessDefinition("invoice:1:abc").getBody();

        assertThat(rawPath.get()).isIn(
                "/repository/process-definitions/invoice:1:abc",
                "/repository/process-definitions/invoice%3A1%3Aabc");
        assertThat(rawPath.get()).doesNotContain("%253A");
        assertThat(definition).isNotNull();
        assertThat(definition.getId()).isEqualTo("invoice:1:abc");
    }

    @Test
    @DisplayName("Process definition resource data is decoded as raw XML")
    void givenXmlResource_whenGetProcessDefinitionResourceData_thenRawXmlReturned() throws IOException {
        AtomicReference<String> rawPath = new AtomicReference<>();
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions><process id="invoice" name="Invoice"/></definitions>
                """;
        server = server((exchange, path) -> {
            rawPath.set(exchange.getRequestURI().getRawPath());
            write(exchange, 200, xml, "text/xml");
        });

        String result = client().getProcessDefinitionResourceData("invoice:1:abc").getBody();

        assertThat(rawPath.get()).isIn(
                "/repository/process-definitions/invoice:1:abc/resourcedata",
                "/repository/process-definitions/invoice%3A1%3Aabc/resourcedata");
        assertThat(result).isEqualTo(xml);
    }

    @Test
    @DisplayName("Structured Flowable not-found details remain available to the service")
    void givenStructuredNotFound_whenGetProcessDefinition_thenRemoteExceptionCarriesNotFoundDetails() throws IOException {
        server = server((exchange, path) -> write(exchange, 404,
                "{\"message\":\"Not found\",\"exception\":\"Could not find a process definition with id 'missing'.\"}"));

        assertThatThrownBy(() -> client().getProcessDefinition("missing"))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Not found");
                    assertThat(exception.getResponseMessage()).contains("Could not find");
                });
    }

    private FlowableProcessApiClient client() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        RequestInterceptor basic = template -> template.header("Authorization", "Basic " + Base64.getEncoder()
                .encodeToString("admin:admin-dev-password".getBytes(StandardCharsets.UTF_8)));
        return Feign.builder()
                .contract(new SpringMvcContract())
                .encoder((object, bodyType, template) -> {
                })
                .decoder(new ResponseEntityDecoder((response, type) -> {
                    if (type == String.class) {
                        return new String(response.body().asInputStream().readAllBytes(), StandardCharsets.UTF_8);
                    }
                    return jsonMapper.readValue(response.body().asInputStream(), jsonMapper.constructType(type));
                }))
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
