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
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class FlowableCmmnApiClientContractTest {

    private final JsonMapper jsonMapper = new JsonMapper();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Case definition list sends filters and maps Flowable case definition JSON")
    void givenFilters_whenListCaseDefinitions_thenQueryParametersAndFieldsMapped() throws IOException {
        AtomicReference<String> query = new AtomicReference<>();
        server = server((exchange, path) -> {
            if ("GET".equals(exchange.getRequestMethod())
                    && FlowableCmmnApiClient.PATH_CASE_DEFINITIONS.equals(path)) {
                query.set(exchange.getRequestURI().getRawQuery());
                write(exchange, 200, """
                        {"data":[{"id":"oneTaskCase:1:abc","url":"http://localhost/cmmn-api/cmmn-repository/case-definitions/oneTaskCase:1:abc","key":"oneTaskCase","version":1,"name":"One task case","category":"examples","deploymentId":"dep-cmmn-1","resource":"oneTaskCase.cmmn","tenantId":"","graphicalNotationDefined":true}],"total":1,"start":0,"size":10,"sort":"name","order":"asc"}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableDataResponse<FlowableCaseDefinition> response = client().listCaseDefinitions(
                "oneTaskCase", "%task%", null, "%One%", null, null, 1, true, "dep-cmmn-1", null, null,
                0, 10, "name", "asc").getBody();

        assertThat(query.get()).contains("key=oneTaskCase");
        assertThat(query.get()).contains("keyLike=%25task%25");
        assertThat(query.get()).contains("nameLike=%25One%25");
        assertThat(query.get()).contains("latest=true");
        assertThat(response).isNotNull();
        FlowableCaseDefinition definition = response.getData().getFirst();
        assertThat(definition.getKey()).isEqualTo("oneTaskCase");
        assertThat(definition.getResource()).isEqualTo("oneTaskCase.cmmn");
        assertThat(definition.isGraphicalNotationDefined()).isTrue();
        assertThat(definition.getTenantId()).isEmpty();
    }

    @Test
    @DisplayName("Case definition CMMN XML is returned as bytes from resourcedata with Accept */*")
    void givenCaseDefinition_whenGetResourceData_thenXmlBytesReturned() throws IOException {
        AtomicReference<String> acceptHeader = new AtomicReference<>();
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="http://www.omg.org/spec/CMMN/20151109/MODEL"><case id="oneTaskCase"/></definitions>
                """;
        server = server((exchange, path) -> {
            acceptHeader.set(exchange.getRequestHeaders().getFirst("Accept"));
            write(exchange, 200, xml, MediaType.TEXT_XML_VALUE);
        });

        byte[] body = client().getCaseDefinitionResourceData("oneTaskCase:1:abc").getBody();

        assertThat(acceptHeader.get()).isEqualTo(MediaType.ALL_VALUE);
        assertThat(new String(body, StandardCharsets.UTF_8)).isEqualTo(xml);
    }

    @Test
    @DisplayName("Case definition image bytes are decoded regardless of response Content-Type")
    void givenJsonContentType_whenGetImage_thenPngBytesReturned() throws IOException {
        byte[] png = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47};
        server = server((exchange, path) -> {
            exchange.getResponseHeaders().add("Content-Type", MediaType.APPLICATION_JSON_VALUE);
            exchange.sendResponseHeaders(200, png.length);
            exchange.getResponseBody().write(png);
            exchange.close();
        });

        byte[] body = client().getCaseDefinitionImage("oneTaskCase:1:abc").getBody();

        assertThat(body).containsExactly(png);
    }

    @Test
    @DisplayName("Runtime stage-overview JSON deserializes to stage rows")
    void givenActiveCase_whenStageOverview_thenStagesMapped() throws IOException {
        server = server((exchange, path) -> {
            if (path.endsWith("/stage-overview")) {
                write(exchange, 200, """
                        [{"id":"stage1","name":"Stage 1","ended":true,"current":false},{"id":"stage2","name":"Stage 2","ended":false,"current":true}]
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        List<FlowableCaseStage> stages = client().getCaseInstanceStageOverview("ci-1").getBody();

        assertThat(stages).hasSize(2);
        assertThat(stages.get(1).getName()).isEqualTo("Stage 2");
        assertThat(stages.get(1).isCurrent()).isTrue();
    }

    @Test
    @DisplayName("POST create case instance sends caseDefinitionId in JSON body")
    void givenCreateRequest_whenCreateCaseInstance_thenBodyMapped() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawBody = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            if ("POST".equals(exchange.getRequestMethod())
                    && FlowableCmmnApiClient.PATH_RUNTIME_CASE_INSTANCES.equals(path)) {
                rawBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                write(exchange, 201, """
                        {"id":"ci-99","url":"http://localhost/cmmn-runtime/case-instances/ci-99","businessKey":"bk-1","caseDefinitionId":"oneTaskCase:1:abc","state":"active","ended":false,"completed":false}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableCaseInstanceCreateRequest request = new FlowableCaseInstanceCreateRequest();
        request.setCaseDefinitionId("oneTaskCase:1:abc");
        request.setBusinessKey("bk-1");

        FlowableCaseInstance instance = client().createCaseInstance(request).getBody();

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawBody.get()).contains("oneTaskCase:1:abc");
        assertThat(rawBody.get()).contains("bk-1");
        assertThat(instance).isNotNull();
        assertThat(instance.getId()).isEqualTo("ci-99");
        assertThat(instance.getBusinessKey()).isEqualTo("bk-1");
    }

    @Test
    @DisplayName("CMMN deployment create sends multipart file part")
    void givenCmmnFile_whenCreateDeployment_thenMultipartPosted() throws IOException {
        AtomicReference<String> contentType = new AtomicReference<>();
        server = server((exchange, path) -> {
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            exchange.getRequestBody().readAllBytes();
            if ("POST".equals(exchange.getRequestMethod())
                    && FlowableCmmnApiClient.PATH_DEPLOYMENTS.equals(path)) {
                write(exchange, 201, """
                        {"id":"dep-cmmn-1","name":"oneTaskCase.cmmn","deploymentTime":"2024-01-01T10:00:00Z","tenantId":""}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        ResponseEntity<FlowableCmmnDeployment> response = client().createDeployment(
                new ByteArrayMultipartFile("oneTaskCase.cmmn", "<definitions/>".getBytes(StandardCharsets.UTF_8)),
                null);

        assertThat(contentType.get()).contains("multipart/form-data");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getId()).isEqualTo("dep-cmmn-1");
    }

    private FlowableCmmnApiClient client() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        RequestInterceptor basic = template -> template.header("Authorization", "Basic "
                + Base64.getEncoder().encodeToString("admin:test".getBytes(StandardCharsets.UTF_8)));
        RequestInterceptor interceptors = template -> {
            basic.apply(template);
            new FlowableCmmnResourceAcceptInterceptor().apply(template);
        };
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
                .decoder(new ResponseEntityDecoder((response, type) -> decodeBody(response, type)))
                .errorDecoder(new FlowableFeignErrorDecoder())
                .client(new Client.Default(null, null))
                .requestInterceptor(interceptors)
                .target(FlowableCmmnApiClient.class, url);
    }

    private Object decodeBody(feign.Response response, Type type) throws IOException {
        if (response.body() == null || type == Void.class) {
            return null;
        }
        if (type == byte[].class) {
            return response.body().asInputStream().readAllBytes();
        }
        if (type instanceof ParameterizedType parameterizedType
                && parameterizedType.getRawType() == List.class) {
            JavaType javaType = jsonMapper.constructType(type);
            return jsonMapper.readValue(response.body().asInputStream(), javaType);
        }
        return jsonMapper.readValue(response.body().asInputStream(), jsonMapper.constructType(type));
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