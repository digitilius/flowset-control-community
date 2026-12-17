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
import io.flowset.control.exception.RemoteEngineParseException;
import io.flowset.control.exception.RemoteProcessEngineException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FlowableDeploymentWriteContractTest {

    private final JsonMapper jsonMapper = new JsonMapper();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("POST creates a deployment with one multipart file part named file and the resource as filename")
    void givenResource_whenCreateDeployment_thenMultipartRequestAndResponseMapped() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> rawQuery = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<byte[]> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            rawQuery.set(exchange.getRequestURI().getRawQuery());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(exchange.getRequestBody().readAllBytes());
            write(exchange, 201, """
                    {"id":"dep-1","name":"Invoice","deploymentTime":"2024-01-01T10:00:00Z","category":"finance","url":"http://localhost/repository/deployments/dep-1","tenantId":"tenant-a"}
                    """);
        });
        byte[] content = new byte[]{0, 1, 2, 65, 66, 67, (byte) 255};

        ResponseEntity<FlowableDeployment> response = client().createDeployment(
                new ByteArrayMultipartFile("invoice process.bpmn", content), null, null);

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/repository/deployments");
        assertThat(rawQuery.get() == null ? "" : rawQuery.get())
                .doesNotContain("deploymentName", "tenantId");
        String requestContentType = contentType.get();
        assertThat(requestContentType).isNotNull().startsWith("multipart/form-data").contains("boundary=");

        MultipartPart part = singleFilePart(body.get(), requestContentType);
        assertThat(part.headers()).contains("Content-Disposition: form-data")
                .contains("name=\"file\"")
                .contains("filename=\"invoice process.bpmn\"")
                .doesNotContain("deploymentName", "tenantId");
        assertThat(part.content()).containsExactly(content);
        assertThat(new String(body.get(), StandardCharsets.ISO_8859_1))
                .doesNotContain("name=\"deploymentName\"", "name=\"tenantId\"");

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        FlowableDeployment deployment = response.getBody();
        assertThat(deployment).isNotNull();
        assertThat(deployment.getId()).isEqualTo("dep-1");
        assertThat(deployment.getName()).isEqualTo("Invoice");
        assertThat(deployment.getDeploymentTime()).isEqualTo("2024-01-01T10:00:00Z");
        assertThat(deployment.getCategory()).isEqualTo("finance");
        assertThat(deployment.getUrl()).endsWith("/repository/deployments/dep-1");
        assertThat(deployment.getTenantId()).isEqualTo("tenant-a");
    }

    @Test
    @DisplayName("deploymentName and tenantId are query parameters only and query encoding round-trips a space and +")
    void givenNameWithSpaceAndPlus_whenCreateDeployment_thenQueryEncodingRoundTrips() throws IOException {
        AtomicReference<String> rawQuery = new AtomicReference<>();
        AtomicReference<byte[]> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            rawQuery.set(exchange.getRequestURI().getRawQuery());
            body.set(exchange.getRequestBody().readAllBytes());
            write(exchange, 201, "{\"id\":\"dep-1\",\"name\":\"My Deployment + 1\"}");
        });
        byte[] content = "<definitions/>".getBytes(StandardCharsets.UTF_8);

        client().createDeployment(new ByteArrayMultipartFile("invoice process.bpmn", content),
                "My Deployment + 1", "tenant-a");

        String query = rawQuery.get();
        assertThat(query).isNotNull();
        Map<String, String> decoded = decodeQuery(query);
        assertThat(decoded).containsOnlyKeys("deploymentName", "tenantId");
        assertThat(decoded.get("deploymentName")).isEqualTo("My Deployment + 1");
        assertThat(decoded.get("tenantId")).isEqualTo("tenant-a");
        assertThat(rawQueryValue(query, "deploymentName")).contains("%2B");
        assertThat(new String(body.get(), StandardCharsets.ISO_8859_1))
                .doesNotContain("deploymentName", "tenantId");
    }

    @Test
    @DisplayName("Null deploymentName and tenantId are omitted from the query string")
    void givenNullNameAndTenant_whenCreateDeployment_thenOptionalQueryParamsOmitted() throws IOException {
        AtomicReference<String> rawQuery = new AtomicReference<>();
        server = server((exchange, path) -> {
            rawQuery.set(exchange.getRequestURI().getRawQuery());
            exchange.getRequestBody().readAllBytes();
            write(exchange, 201, "{\"id\":\"dep-1\"}");
        });

        client().createDeployment(new ByteArrayMultipartFile("process.bpmn",
                "<definitions/>".getBytes(StandardCharsets.UTF_8)), null, null);

        assertThat(rawQuery.get() == null ? "" : rawQuery.get())
                .doesNotContain("deploymentName", "tenantId");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("DELETE sends cascade as a query parameter and accepts 204 no content")
    void givenCascade_whenDeleteDeployment_thenMethodPathQueryAndNoContentAccepted(boolean cascade) throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> rawQuery = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            rawQuery.set(exchange.getRequestURI().getRawQuery());
            writeNoContent(exchange);
        });

        ResponseEntity<Void> response = client().deleteDeployment("d1", cascade);

        assertThat(method.get()).isEqualTo("DELETE");
        assertThat(rawPath.get()).isEqualTo("/repository/deployments/d1");
        assertThat(decodeQuery(rawQuery.get())).containsEntry("cascade", String.valueOf(cascade));
        assertThat(response.getStatusCode().value()).isEqualTo(204);
        assertThat(response.getBody()).isNull();
    }

    @Test
    @DisplayName("DELETE 404 Flowable JSON error body is decoded into RemoteProcessEngineException")
    void givenMissingDeployment_whenDeleteDeployment_thenNotFoundDecoded() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            write(exchange, 404,
                    "{\"message\":\"Not found\",\"exception\":\"Could not find a deployment with id 'missing'.\"}");
        });

        assertThatThrownBy(() -> client().deleteDeployment("missing", true))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Not found");
                    assertThat(exception.getResponseMessage())
                            .contains("Could not find a deployment with id 'missing'");
                });
        assertThat(method.get()).isEqualTo("DELETE");
        assertThat(rawPath.get()).isEqualTo("/repository/deployments/missing");
    }

    @Test
    @DisplayName("POST 500 Flowable JSON error body is decoded into RemoteProcessEngineException")
    void givenServerError_whenCreateDeployment_thenRemoteProcessEngineExceptionPropagated() throws IOException {
        server = server((exchange, path) -> {
            exchange.getRequestBody().readAllBytes();
            write(exchange, 500, """
                    {"message":"Internal Server Error","exception":"org.flowable.common.engine.api.FlowableException: XML error"}
                    """);
        });

        assertThatThrownBy(() -> client().createDeployment(new ByteArrayMultipartFile("process.bpmn",
                "<definitions/>".getBytes(StandardCharsets.UTF_8)), null, null))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception).isNotInstanceOf(RemoteEngineParseException.class);
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Internal Server Error");
                    assertThat(exception.getResponseMessage()).contains("FlowableException: XML error");
                });
    }

    @Test
    @DisplayName("POST 400 Flowable JSON extension error body is decoded into RemoteProcessEngineException")
    void givenBadRequest_whenCreateDeployment_thenRemoteProcessEngineExceptionPropagated() throws IOException {
        server = server((exchange, path) -> {
            exchange.getRequestBody().readAllBytes();
            write(exchange, 400,
                    "{\"message\":\"Bad Request\",\"exception\":\"Unsupported file extension: .txt\"}");
        });

        assertThatThrownBy(() -> client().createDeployment(new ByteArrayMultipartFile("process.txt",
                "text".getBytes(StandardCharsets.UTF_8)), "Deployment", "tenant-a"))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Bad Request");
                    assertThat(exception.getResponseMessage()).contains("Unsupported file extension: .txt");
                });
    }

    private FlowableProcessApiClient client() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        RequestInterceptor basic = template -> template.header("Authorization", "Basic " + Base64.getEncoder()
                .encodeToString("admin:admin-dev-password".getBytes(StandardCharsets.UTF_8)));
        ObjectProvider<FeignHttpMessageConverters> converters = new ObjectProvider<>() {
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

    private static MultipartPart singleFilePart(byte[] body, String contentType) {
        String boundary = boundary(contentType);
        String raw = new String(body, StandardCharsets.ISO_8859_1);
        String delimiter = "--" + boundary;
        assertThat(raw).startsWith(delimiter + "\r\n");
        assertThat(raw.split("Content-Disposition:", -1)).hasSize(2);

        int headersEnd = raw.indexOf("\r\n\r\n");
        assertThat(headersEnd).isGreaterThan(delimiter.length() + 2);
        String headers = raw.substring(delimiter.length() + 2, headersEnd);

        int contentStart = headersEnd + 4;
        String closingDelimiter = "\r\n" + delimiter;
        int contentEnd = raw.indexOf(closingDelimiter, contentStart);
        assertThat(contentEnd).isGreaterThanOrEqualTo(contentStart);
        byte[] content = raw.substring(contentStart, contentEnd).getBytes(StandardCharsets.ISO_8859_1);
        String trailer = raw.substring(contentEnd + closingDelimiter.length());
        assertThat(trailer).startsWith("--");
        return new MultipartPart(headers, content);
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

    private static String rawQueryValue(String rawQuery, String name) {
        for (String pair : rawQuery.split("&")) {
            int separator = pair.indexOf('=');
            String rawName = separator >= 0 ? pair.substring(0, separator) : pair;
            if (name.equals(URLDecoder.decode(rawName, StandardCharsets.UTF_8))) {
                return separator >= 0 ? pair.substring(separator + 1) : "";
            }
        }
        throw new AssertionError("No query parameter " + name + " in " + rawQuery);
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

    private static void writeNoContent(HttpExchange exchange) throws IOException {
        exchange.sendResponseHeaders(204, -1);
        exchange.close();
    }

    @FunctionalInterface
    private interface Responder {
        void respond(HttpExchange exchange, String path) throws IOException;
    }

    private record MultipartPart(String headers, byte[] content) {
    }
}
