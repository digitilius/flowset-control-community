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
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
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

        FlowableDataResponse<FlowableDeployment> page = client().listDeployments(
                0, 1, "deploymentTime", "desc", null, null, null).getBody();

        assertThat(query.get()).contains("start=0", "size=1", "sort=deploymentTime", "order=desc");
        assertThat(page).isNotNull();
        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getData()).hasSize(1);
        assertThat(page.getData().get(0).getDeploymentTime()).isEqualTo("2010-10-13T14:54:26.750+0000");
    }

    @Test
    @DisplayName("Deployment query sends filters, tenant and withoutTenantId")
    void givenDeploymentQuery_whenListDeployments_thenQueryEncodedAndResponseMapped() throws IOException {
        AtomicReference<String> query = new AtomicReference<>();
        server = server((exchange, path) -> {
            query.set(exchange.getRequestURI().getRawQuery());
            if ("/repository/deployments".equals(path)) {
                write(exchange, 200, """
                        {"data":[{"id":"d1","name":"Approval","deploymentTime":"2010-10-13T14:54:26.750+0000","category":"finance","url":"http://localhost/process-api/repository/deployments/d1","tenantId":"tenant-a"}],"total":1,"start":0,"sort":"name","order":"desc","size":10}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableDataResponse<FlowableDeployment> page = client().listDeployments(
                0, 10, "name", "desc", "%Approval%", "tenant-a", true).getBody();

        assertThat(query.get()).contains("start=0", "size=10", "sort=name", "order=desc",
                "nameLike=%25Approval%25", "tenantId=tenant-a", "withoutTenantId=true");
        assertThat(page).isNotNull();
        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getData()).hasSize(1);
        FlowableDeployment deployment = page.getData().getFirst();
        assertThat(deployment.getId()).isEqualTo("d1");
        assertThat(deployment.getName()).isEqualTo("Approval");
        assertThat(deployment.getDeploymentTime()).isEqualTo("2010-10-13T14:54:26.750+0000");
        assertThat(deployment.getCategory()).isEqualTo("finance");
        assertThat(deployment.getUrl()).endsWith("/repository/deployments/d1");
        assertThat(deployment.getTenantId()).isEqualTo("tenant-a");
    }

    @Test
    @DisplayName("Null optional deployment parameters are omitted")
    void givenOptionalDeploymentParametersAbsent_whenListDeployments_thenParametersOmitted() throws IOException {
        AtomicReference<String> query = new AtomicReference<>();
        server = server((exchange, path) -> {
            query.set(exchange.getRequestURI().getRawQuery());
            write(exchange, 200, "{\"data\":[],\"total\":0,\"start\":0,\"size\":0}");
        });

        client().listDeployments(0, 1, null, null, null, null, null);

        assertThat(query.get()).contains("start=0", "size=1")
                .doesNotContain("sort=", "order=", "nameLike=", "tenantId=", "withoutTenantId=");
    }

    @Test
    @DisplayName("Single deployment is fetched by id")
    void givenDeploymentId_whenGetDeployment_thenPathMapped() throws IOException {
        AtomicReference<String> rawPath = new AtomicReference<>();
        server = server((exchange, path) -> {
            rawPath.set(exchange.getRequestURI().getRawPath());
            write(exchange, 200, "{\"id\":\"d1\",\"name\":\"Approval\",\"tenantId\":\"tenant-a\"}");
        });

        FlowableDeployment deployment = client().getDeployment("d1").getBody();

        assertThat(rawPath.get()).isEqualTo("/repository/deployments/d1");
        assertThat(deployment).isNotNull();
        assertThat(deployment.getId()).isEqualTo("d1");
        assertThat(deployment.getName()).isEqualTo("Approval");
        assertThat(deployment.getTenantId()).isEqualTo("tenant-a");
    }

    @Test
    @DisplayName("Missing deployment returns structured not-found details")
    void givenDeploymentId_whenGetDeployment_thenNotFoundDetailsCarried() throws IOException {
        server = server((exchange, path) -> write(exchange, 404,
                "{\"message\":\"Not found\",\"exception\":\"Could not find a deployment with id 'missing'.\"}"));

        assertThatThrownBy(() -> client().getDeployment("missing"))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Not found");
                    assertThat(exception.getResponseMessage()).contains("Could not find");
                });
    }

    @Test
    @DisplayName("Deployment resources are decoded from a raw JSON array")
    void givenDeployment_whenGetDeploymentResources_thenListDecodedFromJsonArray() throws IOException {
        AtomicReference<String> rawPath = new AtomicReference<>();
        String body = """
                [{"id":"diagrams/process.bpmn","url":"http://localhost/process-api/repository/deployments/d1/resources/diagrams/process.bpmn","contentUrl":"http://localhost/process-api/repository/deployments/d1/resourcedata/diagrams/process.bpmn","mediaType":"text/xml","type":"processDefinition"}]
                """;
        server = server((exchange, path) -> {
            rawPath.set(exchange.getRequestURI().getRawPath());
            write(exchange, 200, body);
        });

        List<FlowableDeploymentResource> resources = client().getDeploymentResources("d1").getBody();

        assertThat(rawPath.get()).isEqualTo("/repository/deployments/d1/resources");
        assertThat(resources).isNotNull();
        assertThat(resources).hasSize(1);
        FlowableDeploymentResource resource = resources.getFirst();
        assertThat(resource.getId()).isEqualTo("diagrams/process.bpmn");
        assertThat(resource.getUrl()).endsWith("/resources/diagrams/process.bpmn");
        assertThat(resource.getContentUrl()).endsWith("/resourcedata/diagrams/process.bpmn");
        assertThat(resource.getMediaType()).isEqualTo("text/xml");
        assertThat(resource.getType()).isEqualTo("processDefinition");
    }

    @Test
    @DisplayName("Resource name with slash, space and plus stays one encoded path segment and bytes are unchanged")
    void givenResourceNameWithSlashAndSpecialCharacters_whenGetDeploymentResourceData_thenSingleEncodedPathSegmentAndBytesReturned()
            throws IOException {
        AtomicReference<String> rawPath = new AtomicReference<>();
        byte[] bytes = new byte[]{0, 1, 2, 65, 66, 67, (byte) 255};
        server = server((exchange, path) -> {
            rawPath.set(exchange.getRequestURI().getRawPath());
            exchange.getResponseHeaders().add("Content-Type", "application/octet-stream");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });

        URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
                + "/repository/deployments/d1/resourcedata/diagrams%2Fmy%20process%2Bfinal.bpmn");
        byte[] result = client().getDeploymentResourceData(uri).getBody();

        assertThat(rawPath.get()).isEqualTo(
                "/repository/deployments/d1/resourcedata/diagrams%2Fmy%20process%2Bfinal.bpmn");
        assertThat(rawPath.get()).doesNotContain("%252F", "%2520", "%252B");
        assertThat(rawPath.get().substring("/repository/deployments/d1/resourcedata/".length()))
                .doesNotContain("/");
        assertThat(result).containsExactly(bytes);
    }

    @Test
    @DisplayName("Plain resource name reaches resourcedata path and bytes are returned unchanged")
    void givenPlainResourceName_whenGetDeploymentResourceData_thenPathSegmentAndBytesReturned() throws IOException {
        AtomicReference<String> rawPath = new AtomicReference<>();
        byte[] bytes = "<definitions/>".getBytes(StandardCharsets.UTF_8);
        server = server((exchange, path) -> {
            rawPath.set(exchange.getRequestURI().getRawPath());
            exchange.getResponseHeaders().add("Content-Type", "text/xml");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });

        URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
                + "/repository/deployments/d1/resourcedata/process.bpmn");
        byte[] result = client().getDeploymentResourceData(uri).getBody();

        assertThat(rawPath.get()).isEqualTo("/repository/deployments/d1/resourcedata/process.bpmn");
        assertThat(result).containsExactly(bytes);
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

    @Test
    @DisplayName("Runtime process instance query sends filters in the JSON body and paging/sort in query params")
    void givenRuntimeQueryRequest_whenQueryProcessInstances_thenPostBodyQueryParamsAndResponseMapped()
            throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            query.set(exchange.getRequestURI().getRawQuery());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if ("POST".equals(exchange.getRequestMethod()) && "/query/process-instances".equals(path)) {
                write(exchange, 200, """
                        {"data":[{"id":"pi-1","url":"http://localhost/process-api/runtime/process-instances/pi-1","businessKey":"BK-1","processDefinitionId":"invoice:3:abc","suspended":true,"tenantId":"tenant-a"}],"total":1,"start":2,"size":25}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableProcessInstanceQueryRequest request = new FlowableProcessInstanceQueryRequest();
        request.setProcessInstanceId("pi-1");
        request.setProcessInstanceIds(new LinkedHashSet<>(List.of("pi-a", "pi-b")));
        request.setProcessDefinitionId("invoice:1:abc");
        request.setProcessDefinitionKey("invoice");
        request.setProcessBusinessKeyLike("%Approval%");
        request.setSuspended(true);
        request.setActiveActivityIds(new LinkedHashSet<>(List.of("task-a")));
        request.setTenantId("tenant-a");
        request.setDeploymentId("dep-1");

        FlowableDataResponse<FlowableProcessInstance> page = client().queryProcessInstances(
                request, 2, 25, "startTime", "desc").getBody();

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/query/process-instances");
        assertThat(query.get()).contains("start=2", "size=25", "sort=startTime", "order=desc");
        assertThat(contentType.get()).contains("application/json");
        assertThat(body.get()).contains("\"processInstanceId\":\"pi-1\"",
                "\"processInstanceIds\":[\"pi-a\",\"pi-b\"]",
                "\"processDefinitionId\":\"invoice:1:abc\"",
                "\"processDefinitionKey\":\"invoice\"",
                "\"processBusinessKeyLike\":\"%Approval%\"",
                "\"suspended\":true",
                "\"activeActivityIds\":[\"task-a\"]",
                "\"tenantId\":\"tenant-a\"",
                "\"deploymentId\":\"dep-1\"")
                .doesNotContain("unfinished");
        assertThat(page).isNotNull();
        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getData()).hasSize(1);
        FlowableProcessInstance instance = page.getData().getFirst();
        assertThat(instance.getId()).isEqualTo("pi-1");
        assertThat(instance.getBusinessKey()).isEqualTo("BK-1");
        assertThat(instance.getProcessDefinitionId()).isEqualTo("invoice:3:abc");
        assertThat(instance.getSuspended()).isTrue();
        assertThat(instance.getTenantId()).isEqualTo("tenant-a");
    }

    @Test
    @DisplayName("Null runtime paging and sort parameters are omitted while the body is still sent")
    void givenRuntimeQueryRequestWithoutPaging_whenQueryProcessInstances_thenOptionalQueryParamsOmitted()
            throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            query.set(exchange.getRequestURI().getRawQuery());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            write(exchange, 200, "{\"data\":[],\"total\":0,\"start\":0,\"size\":0}");
        });

        FlowableProcessInstanceQueryRequest request = new FlowableProcessInstanceQueryRequest();
        request.setProcessInstanceId("pi-1");

        FlowableDataResponse<FlowableProcessInstance> page = client().queryProcessInstances(
                request, null, null, null, null).getBody();

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/query/process-instances");
        assertThat(query.get() == null ? "" : query.get())
                .doesNotContain("start=", "size=", "sort=", "order=");
        assertThat(body.get()).contains("\"processInstanceId\":\"pi-1\"")
                .doesNotContain("tenantId", "unfinished");
        assertThat(page).isNotNull();
        assertThat(page.getData()).isEmpty();
    }

    @Test
    @DisplayName("Historic process instance query sends filters in the JSON body and paging/sort in query params")
    void givenHistoricQueryRequest_whenQueryHistoricProcessInstances_thenPostBodyQueryParamsAndResponseMapped()
            throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            query.set(exchange.getRequestURI().getRawQuery());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if ("POST".equals(exchange.getRequestMethod()) && "/query/historic-process-instances".equals(path)) {
                write(exchange, 200, """
                        {"data":[{"id":"pi-1","businessKey":"BK-1","processDefinitionId":"invoice:3:abc","processDefinitionName":"Invoice","startTime":"2024-01-01T10:00:00Z","endTime":"2024-01-02T11:30:00Z","durationInMillis":91800000,"state":"cancelled","deleteReason":"terminated","tenantId":"tenant-a"}],"total":1,"start":2,"size":25}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableHistoricProcessInstanceQueryRequest request = new FlowableHistoricProcessInstanceQueryRequest();
        request.setProcessInstanceId("pi-1");
        request.setProcessInstanceIds(List.of("pi-a", "pi-b"));
        request.setProcessDefinitionId("invoice:1:abc");
        request.setProcessDefinitionKey("invoice");
        request.setProcessBusinessKeyLike("%Approval%");
        request.setFinished(true);
        request.setActiveActivityIds(new LinkedHashSet<>(List.of("task-a")));
        request.setStartedAfter("2024-01-01T10:00:00Z");
        request.setStartedBefore("2024-01-02T10:00:00Z");
        request.setFinishedAfter("2024-01-03T10:00:00Z");
        request.setFinishedBefore("2024-01-04T10:00:00Z");
        request.setTenantId("tenant-a");

        FlowableDataResponse<FlowableHistoricProcessInstance> page = client().queryHistoricProcessInstances(
                request, 2, 25, "startTime", "desc").getBody();

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/query/historic-process-instances");
        assertThat(query.get()).contains("start=2", "size=25", "sort=startTime", "order=desc");
        assertThat(contentType.get()).contains("application/json");
        assertThat(body.get()).contains("\"processInstanceId\":\"pi-1\"",
                "\"processInstanceIds\":[\"pi-a\",\"pi-b\"]",
                "\"processDefinitionId\":\"invoice:1:abc\"",
                "\"processDefinitionKey\":\"invoice\"",
                "\"processBusinessKeyLike\":\"%Approval%\"",
                "\"finished\":true",
                "\"activeActivityIds\":[\"task-a\"]",
                "\"startedAfter\":\"2024-01-01T10:00:00Z\"",
                "\"startedBefore\":\"2024-01-02T10:00:00Z\"",
                "\"finishedAfter\":\"2024-01-03T10:00:00Z\"",
                "\"finishedBefore\":\"2024-01-04T10:00:00Z\"",
                "\"tenantId\":\"tenant-a\"")
                .doesNotContain("unfinished");
        assertThat(page).isNotNull();
        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getData()).hasSize(1);
        FlowableHistoricProcessInstance instance = page.getData().getFirst();
        assertThat(instance.getId()).isEqualTo("pi-1");
        assertThat(instance.getBusinessKey()).isEqualTo("BK-1");
        assertThat(instance.getProcessDefinitionId()).isEqualTo("invoice:3:abc");
        assertThat(instance.getProcessDefinitionName()).isEqualTo("Invoice");
        assertThat(instance.getStartTime()).isEqualTo("2024-01-01T10:00:00Z");
        assertThat(instance.getEndTime()).isEqualTo("2024-01-02T11:30:00Z");
        assertThat(instance.getDurationInMillis()).isEqualTo(91800000L);
        assertThat(instance.getState()).isEqualTo("cancelled");
        assertThat(instance.getDeleteReason()).isEqualTo("terminated");
        assertThat(instance.getTenantId()).isEqualTo("tenant-a");
    }

    @Test
    @DisplayName("Null historic paging and sort parameters are omitted while the body is still sent")
    void givenHistoricQueryRequestWithoutPaging_whenQueryHistoricProcessInstances_thenOptionalQueryParamsOmitted()
            throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            query.set(exchange.getRequestURI().getRawQuery());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            write(exchange, 200, "{\"data\":[],\"total\":0,\"start\":0,\"size\":0}");
        });

        FlowableHistoricProcessInstanceQueryRequest request = new FlowableHistoricProcessInstanceQueryRequest();
        request.setProcessInstanceId("pi-1");
        request.setFinished(false);

        FlowableDataResponse<FlowableHistoricProcessInstance> page = client().queryHistoricProcessInstances(
                request, null, null, null, null).getBody();

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/query/historic-process-instances");
        assertThat(query.get() == null ? "" : query.get())
                .doesNotContain("start=", "size=", "sort=", "order=");
        assertThat(body.get()).contains("\"processInstanceId\":\"pi-1\"", "\"finished\":false")
                .doesNotContain("tenantId", "unfinished");
        assertThat(page).isNotNull();
        assertThat(page.getData()).isEmpty();
    }

    @Test
    @DisplayName("Single historic process instance is fetched by id")
    void givenHistoricProcessInstanceId_whenGetHistoricProcessInstance_thenGetPathAndResponseMapped()
            throws IOException {
        AtomicReference<String> rawPath = new AtomicReference<>();
        server = server((exchange, path) -> {
            rawPath.set(exchange.getRequestURI().getRawPath());
            write(exchange, 200, """
                    {"id":"instance-1","businessKey":"BK-1","processDefinitionId":"invoice:3:abc","state":"running","startTime":"2024-01-01T10:00:00Z","tenantId":"tenant-a"}
                    """);
        });

        FlowableHistoricProcessInstance instance = client().getHistoricProcessInstance("instance-1").getBody();

        assertThat(rawPath.get()).isEqualTo("/history/historic-process-instances/instance-1");
        assertThat(instance).isNotNull();
        assertThat(instance.getId()).isEqualTo("instance-1");
        assertThat(instance.getBusinessKey()).isEqualTo("BK-1");
        assertThat(instance.getProcessDefinitionId()).isEqualTo("invoice:3:abc");
        assertThat(instance.getState()).isEqualTo("running");
        assertThat(instance.getStartTime()).isEqualTo("2024-01-01T10:00:00Z");
        assertThat(instance.getTenantId()).isEqualTo("tenant-a");
    }

    @Test
    @DisplayName("Missing historic process instance returns structured not-found details")
    void givenMissingHistoricProcessInstance_whenGetHistoricProcessInstance_thenNotFoundDetailsCarried()
            throws IOException {
        server = server((exchange, path) -> write(exchange, 404,
                "{\"message\":\"Not found\",\"exception\":\"Could not find a process instance with id 'missing'.\"}"));

        assertThatThrownBy(() -> client().getHistoricProcessInstance("missing"))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Not found");
                    assertThat(exception.getResponseMessage()).contains("Could not find");
                });
    }

    @Test
    @DisplayName("Runtime task query uses POST /query/tasks with JSON body, paging params and response envelope")
    void givenRuntimeTaskQueryRequest_whenQueryTasks_thenPostBodyQueryParamsAndResponseMapped() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            query.set(exchange.getRequestURI().getRawQuery());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if ("POST".equals(exchange.getRequestMethod()) && "/query/tasks".equals(path)) {
                write(exchange, 200, """
                        {"data":[{"id":"task-1","name":"Approve invoice","assignee":"kermit","owner":"fozzie","description":"Check invoice","priority":50,"suspended":true,"delegationState":"pending","taskDefinitionKey":"approveTask","formKey":"form-1","tenantId":"tenant-a","parentTaskId":"parent-1","executionId":"exec-1","processInstanceId":"pi-1","processDefinitionId":"invoice:3:abc","createTime":"2024-01-01T10:00:00Z","dueDate":"2024-01-02T10:00:00Z"}],"total":1,"start":0,"size":10}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableTaskQueryRequest request = new FlowableTaskQueryRequest();
        request.setTaskId("task-1");
        request.setProcessInstanceId("pi-1");
        request.setProcessDefinitionKey("invoice");
        request.setTaskDefinitionKeyLike("%approve%");
        request.setNameLike("%Approve%");
        request.setAssigneeLike("%ker%");
        request.setUnassigned(true);
        request.setActive(true);
        request.setCreatedAfter("2024-01-01T10:00:00Z");
        request.setCreatedBefore("2024-01-02T10:00:00Z");
        request.setTenantId("tenant-a");

        FlowableDataResponse<FlowableTask> page = client().queryTasks(
                request, 0, 10, "createTime", "desc").getBody();

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/query/tasks");
        assertThat(rawPath.get()).doesNotContain("/runtime/tasks");
        assertThat(query.get()).contains("start=0", "size=10", "sort=createTime", "order=desc");
        assertThat(contentType.get()).contains("application/json");
        assertThat(body.get()).contains("\"taskId\":\"task-1\"",
                "\"processInstanceId\":\"pi-1\"",
                "\"processDefinitionKey\":\"invoice\"",
                "\"taskDefinitionKeyLike\":\"%approve%\"",
                "\"nameLike\":\"%Approve%\"",
                "\"assigneeLike\":\"%ker%\"",
                "\"unassigned\":true",
                "\"active\":true",
                "\"createdAfter\":\"2024-01-01T10:00:00Z\"",
                "\"createdBefore\":\"2024-01-02T10:00:00Z\"",
                "\"tenantId\":\"tenant-a\"");
        assertThat(page).isNotNull();
        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getData()).hasSize(1);
        FlowableTask task = page.getData().getFirst();
        assertThat(task.getId()).isEqualTo("task-1");
        assertThat(task.getName()).isEqualTo("Approve invoice");
        assertThat(task.getAssignee()).isEqualTo("kermit");
        assertThat(task.getOwner()).isEqualTo("fozzie");
        assertThat(task.getDescription()).isEqualTo("Check invoice");
        assertThat(task.getPriority()).isEqualTo(50);
        assertThat(task.getSuspended()).isTrue();
        assertThat(task.getDelegationState()).isEqualTo("pending");
        assertThat(task.getTaskDefinitionKey()).isEqualTo("approveTask");
        assertThat(task.getFormKey()).isEqualTo("form-1");
        assertThat(task.getTenantId()).isEqualTo("tenant-a");
        assertThat(task.getParentTaskId()).isEqualTo("parent-1");
        assertThat(task.getExecutionId()).isEqualTo("exec-1");
        assertThat(task.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(task.getProcessDefinitionId()).isEqualTo("invoice:3:abc");
        assertThat(task.getCreateTime()).isEqualTo("2024-01-01T10:00:00Z");
        assertThat(task.getDueDate()).isEqualTo("2024-01-02T10:00:00Z");
    }

    @Test
    @DisplayName("Historic activity instance query uses POST /query/historic-activity-instances with activity body and one-row paging")
    void givenActivityInstanceQuery_whenQueryHistoricActivityInstances_thenPostBodyQueryParamsAndResponseMapped()
            throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            query.set(exchange.getRequestURI().getRawQuery());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if ("POST".equals(exchange.getRequestMethod()) && "/query/historic-activity-instances".equals(path)) {
                write(exchange, 200, """
                        {"data":[{"id":"act-1","taskId":"task-9","activityId":"approve"}],"total":1,"start":0,"size":1}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableDataResponse<FlowableHistoricActivityInstance> page = client()
                .queryHistoricActivityInstances(java.util.Map.of("activityInstanceId", "act-1"), 0, 1)
                .getBody();

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/query/historic-activity-instances");
        assertThat(query.get()).contains("start=0", "size=1");
        assertThat(body.get()).contains("\"activityInstanceId\":\"act-1\"");
        assertThat(page).isNotNull();
        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getData()).hasSize(1);
        FlowableHistoricActivityInstance activity = page.getData().getFirst();
        assertThat(activity.getId()).isEqualTo("act-1");
        assertThat(activity.getTaskId()).isEqualTo("task-9");
    }

    @Test
    @DisplayName("Historic task query uses POST /query/historic-task-instances with JSON body and paging params")
    void givenHistoricTaskQueryRequest_whenQueryHistoricTaskInstances_thenPostBodyQueryParamsAndResponseMapped()
            throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            query.set(exchange.getRequestURI().getRawQuery());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if ("POST".equals(exchange.getRequestMethod()) && "/query/historic-task-instances".equals(path)) {
                write(exchange, 200, """
                        {"data":[{"id":"task-1","processDefinitionId":"invoice:3:abc","processInstanceId":"pi-1","executionId":"exec-1","name":"Approve invoice","description":"Check invoice","deleteReason":"completed","owner":"fozzie","assignee":"kermit","startTime":"2024-01-01T10:00:00Z","endTime":"2024-01-02T10:00:00Z","durationInMillis":86400000,"claimTime":"2024-01-01T11:00:00Z","taskDefinitionKey":"approveTask","formKey":"form-1","priority":50,"dueDate":"2024-01-03T10:00:00Z","parentTaskId":"parent-1","tenantId":"tenant-a"}],"total":1,"start":2,"size":25}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableHistoricTaskQueryRequest request = new FlowableHistoricTaskQueryRequest();
        request.setTaskId("task-1");
        request.setProcessInstanceId("pi-1");
        request.setProcessDefinitionKey("invoice");
        request.setTaskDefinitionKeyLike("%approve%");
        request.setTaskNameLike("%Approve%");
        request.setTaskAssigneeLike("%ker%");
        request.setTaskCreatedAfter("2024-01-01T10:00:00Z");
        request.setTaskCreatedBefore("2024-01-02T10:00:00Z");
        request.setTenantId("tenant-a");

        FlowableDataResponse<FlowableHistoricTaskInstance> page = client().queryHistoricTaskInstances(
                request, 2, 25, "startTime", "desc").getBody();

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/query/historic-task-instances");
        assertThat(query.get()).contains("start=2", "size=25", "sort=startTime", "order=desc");
        assertThat(contentType.get()).contains("application/json");
        assertThat(body.get()).contains("\"taskId\":\"task-1\"",
                "\"processInstanceId\":\"pi-1\"",
                "\"processDefinitionKey\":\"invoice\"",
                "\"taskDefinitionKeyLike\":\"%approve%\"",
                "\"taskNameLike\":\"%Approve%\"",
                "\"taskAssigneeLike\":\"%ker%\"",
                "\"taskCreatedAfter\":\"2024-01-01T10:00:00Z\"",
                "\"taskCreatedBefore\":\"2024-01-02T10:00:00Z\"",
                "\"tenantId\":\"tenant-a\"");
        assertThat(page).isNotNull();
        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getData()).hasSize(1);
        FlowableHistoricTaskInstance task = page.getData().getFirst();
        assertThat(task.getId()).isEqualTo("task-1");
        assertThat(task.getProcessDefinitionId()).isEqualTo("invoice:3:abc");
        assertThat(task.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(task.getExecutionId()).isEqualTo("exec-1");
        assertThat(task.getName()).isEqualTo("Approve invoice");
        assertThat(task.getDescription()).isEqualTo("Check invoice");
        assertThat(task.getDeleteReason()).isEqualTo("completed");
        assertThat(task.getOwner()).isEqualTo("fozzie");
        assertThat(task.getAssignee()).isEqualTo("kermit");
        assertThat(task.getStartTime()).isEqualTo("2024-01-01T10:00:00Z");
        assertThat(task.getEndTime()).isEqualTo("2024-01-02T10:00:00Z");
        assertThat(task.getDurationInMillis()).isEqualTo(86400000L);
        assertThat(task.getClaimTime()).isEqualTo("2024-01-01T11:00:00Z");
        assertThat(task.getTaskDefinitionKey()).isEqualTo("approveTask");
        assertThat(task.getFormKey()).isEqualTo("form-1");
        assertThat(task.getPriority()).isEqualTo(50);
        assertThat(task.getDueDate()).isEqualTo("2024-01-03T10:00:00Z");
        assertThat(task.getParentTaskId()).isEqualTo("parent-1");
        assertThat(task.getTenantId()).isEqualTo("tenant-a");
    }

    @Test
    @DisplayName("Single historic task is fetched by GET /history/historic-task-instances/{taskId}")
    void givenHistoricTaskId_whenGetHistoricTaskInstance_thenGetPathAndResponseMapped() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            write(exchange, 200, """
                    {"id":"task-1","processDefinitionId":"invoice:3:abc","startTime":"2024-01-01T10:00:00Z","tenantId":"tenant-a"}
                    """);
        });

        FlowableHistoricTaskInstance task = client().getHistoricTaskInstance("task-1").getBody();

        assertThat(method.get()).isEqualTo("GET");
        assertThat(rawPath.get()).isEqualTo("/history/historic-task-instances/task-1");
        assertThat(task).isNotNull();
        assertThat(task.getId()).isEqualTo("task-1");
        assertThat(task.getProcessDefinitionId()).isEqualTo("invoice:3:abc");
        assertThat(task.getStartTime()).isEqualTo("2024-01-01T10:00:00Z");
        assertThat(task.getTenantId()).isEqualTo("tenant-a");
    }

    @Test
    @DisplayName("Missing historic task returns structured not-found details")
    void givenMissingHistoricTask_whenGetHistoricTaskInstance_thenNotFoundDetailsCarried() throws IOException {
        server = server((exchange, path) -> write(exchange, 404,
                "{\"message\":\"Not found\",\"exception\":\"Could not find a task with id 'missing'.\"}"));

        assertThatThrownBy(() -> client().getHistoricTaskInstance("missing"))
                .isInstanceOfSatisfying(RemoteProcessEngineException.class, exception -> {
                    assertThat(exception.getEngineExceptionType()).isEqualTo("Not found");
                    assertThat(exception.getResponseMessage()).contains("Could not find");
                });
    }

    @Test
    @DisplayName("Single runtime task is fetched by GET /runtime/tasks/{taskId}")
    void givenRuntimeTaskId_whenGetTask_thenGetPathAndResponseMapped() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            write(exchange, 200, "{\"id\":\"task-1\",\"suspended\":true,\"tenantId\":\"tenant-a\"}");
        });

        FlowableTask task = client().getTask("task-1").getBody();

        assertThat(method.get()).isEqualTo("GET");
        assertThat(rawPath.get()).isEqualTo("/runtime/tasks/task-1");
        assertThat(task).isNotNull();
        assertThat(task.getId()).isEqualTo("task-1");
        assertThat(task.getSuspended()).isTrue();
        assertThat(task.getTenantId()).isEqualTo("tenant-a");
    }

    @Test
    @DisplayName("Variable instance query uses POST /query/variable-instances with JSON body, paging params and response envelope")
    void givenVariableQueryRequest_whenQueryVariableInstances_thenPostBodyQueryParamsAndResponseMapped()
            throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            query.set(exchange.getRequestURI().getRawQuery());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if ("POST".equals(exchange.getRequestMethod()) && "/query/variable-instances".equals(path)) {
                write(exchange, 200, """
                        {"data":[{"id":"var-1","processInstanceId":"pi-1","taskId":"task-1","executionId":"exec-1","variable":{"name":"amount","type":"integer","value":42,"valueUrl":"http://localhost/process-api/runtime/variable-instances/var-1/data"}}],"total":1,"start":2,"size":25}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableVariableQueryRequest request = new FlowableVariableQueryRequest();
        request.setExcludeTaskVariables(true);
        request.setTaskId("task-1");
        request.setExecutionId("exec-1");
        request.setProcessInstanceId("pi-1");
        request.setVariableName("amount");
        request.setVariableNameLike("%am%");
        request.setExcludeLocalVariables(false);

        FlowableDataResponse<FlowableVariableInstanceResponse> page = client().queryVariableInstances(
                request, 2, 25, "variableName", "desc").getBody();

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/query/variable-instances");
        assertThat(query.get()).contains("start=2", "size=25", "sort=variableName", "order=desc");
        assertThat(contentType.get()).contains("application/json");
        assertThat(body.get()).contains("\"excludeTaskVariables\":true",
                        "\"taskId\":\"task-1\"",
                        "\"executionId\":\"exec-1\"",
                        "\"processInstanceId\":\"pi-1\"",
                        "\"variableName\":\"amount\"",
                        "\"variableNameLike\":\"%am%\"",
                        "\"excludeLocalVariables\":false")
                .doesNotContain("tenantId");
        assertThat(page).isNotNull();
        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getData()).hasSize(1);
        FlowableVariableInstanceResponse variable = page.getData().getFirst();
        assertThat(variable.getId()).isEqualTo("var-1");
        assertThat(variable.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(variable.getTaskId()).isEqualTo("task-1");
        assertThat(variable.getExecutionId()).isEqualTo("exec-1");
        assertThat(variable.getVariable()).isNotNull();
        assertThat(variable.getVariable().getName()).isEqualTo("amount");
        assertThat(variable.getVariable().getType()).isEqualTo("integer");
        assertThat(variable.getVariable().getValue()).isEqualTo(42);
        assertThat(variable.getVariable().getValueUrl())
                .endsWith("/runtime/variable-instances/var-1/data");
    }

    @Test
    @DisplayName("Historic variable instance query uses POST /query/historic-variable-instances with JSON body, paging params and response envelope")
    void givenHistoricVariableQueryRequest_whenQueryHistoricVariableInstances_thenPostBodyQueryParamsAndResponseMapped()
            throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            query.set(exchange.getRequestURI().getRawQuery());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if ("POST".equals(exchange.getRequestMethod())
                    && "/query/historic-variable-instances".equals(path)) {
                write(exchange, 200, """
                        {"data":[{"id":"hvar-1","processInstanceId":"pi-1","taskId":"task-1","executionId":"exec-1","variable":{"name":"amount","type":"integer","value":42,"valueUrl":"http://localhost/process-api/runtime/variable-instances/hvar-1/data"}}],"total":1,"start":2,"size":25}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableVariableQueryRequest request = new FlowableVariableQueryRequest();
        request.setExcludeTaskVariables(true);
        request.setTaskId("task-1");
        request.setExecutionId("exec-1");
        request.setProcessInstanceId("pi-1");
        request.setVariableName("amount");
        request.setVariableNameLike("%am%");
        request.setExcludeLocalVariables(false);

        FlowableDataResponse<FlowableVariableInstanceResponse> page = client().queryHistoricVariableInstances(
                request, 2, 25, "variableName", "desc").getBody();

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/query/historic-variable-instances");
        assertThat(query.get()).contains("start=2", "size=25", "sort=variableName", "order=desc");
        assertThat(contentType.get()).contains("application/json");
        assertThat(body.get()).contains("\"excludeTaskVariables\":true",
                        "\"taskId\":\"task-1\"",
                        "\"executionId\":\"exec-1\"",
                        "\"processInstanceId\":\"pi-1\"",
                        "\"variableName\":\"amount\"",
                        "\"variableNameLike\":\"%am%\"",
                        "\"excludeLocalVariables\":false")
                .doesNotContain("tenantId");
        assertThat(page).isNotNull();
        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getData()).hasSize(1);
        FlowableVariableInstanceResponse variable = page.getData().getFirst();
        assertThat(variable.getId()).isEqualTo("hvar-1");
        assertThat(variable.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(variable.getTaskId()).isEqualTo("task-1");
        assertThat(variable.getExecutionId()).isEqualTo("exec-1");
        assertThat(variable.getVariable()).isNotNull();
        assertThat(variable.getVariable().getName()).isEqualTo("amount");
        assertThat(variable.getVariable().getType()).isEqualTo("integer");
        assertThat(variable.getVariable().getValue()).isEqualTo(42);
    }

    @Test
    @DisplayName("Variable binary data is fetched from GET /runtime/variable-instances/{id}/data and bytes returned unchanged")
    void givenVariableId_whenGetVariableInstanceBinary_thenGetPathAndBytesReturned() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        byte[] bytes = new byte[]{0, 1, 2, 65, 66, 67, (byte) 255};
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            exchange.getResponseHeaders().add("Content-Type", "application/octet-stream");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });

        byte[] result = client().getVariableInstanceBinary("var-1").getBody();

        assertThat(method.get()).isEqualTo("GET");
        assertThat(rawPath.get()).isEqualTo("/runtime/variable-instances/var-1/data");
        assertThat(result).containsExactly(bytes);
    }

    @Test
    @DisplayName("Typed historic activity query sends filters in JSON body with paging/sort and decodes all response fields")
    void givenTypedHistoricActivityQuery_whenQueryHistoricActivityInstances_thenPostBodyQueryParamsAndResponseMapped()
            throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            query.set(exchange.getRequestURI().getRawQuery());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if ("POST".equals(exchange.getRequestMethod()) && "/query/historic-activity-instances".equals(path)) {
                write(exchange, 200, """
                        {"data":[{"id":"act-1","activityId":"approveTask","activityName":"Approve invoice","activityType":"userTask","processDefinitionId":"invoice:3:abc","processInstanceId":"pi-1","executionId":"exec-1","taskId":"task-9","calledProcessInstanceId":"called-1","assignee":"kermit","startTime":"2024-01-01T10:00:00Z","endTime":"2024-01-02T10:00:00Z","durationInMillis":86400000,"tenantId":"tenant-a"}],"total":1,"start":2,"size":25}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableHistoricActivityInstanceQueryRequest request = new FlowableHistoricActivityInstanceQueryRequest();
        request.setActivityInstanceId("act-1");
        request.setActivityId("approveTask");
        request.setActivityName("Approve invoice");
        request.setActivityType("userTask");
        request.setExecutionId("exec-1");
        request.setFinished(true);
        request.setTaskAssignee("kermit");
        request.setProcessInstanceId("pi-1");
        request.setProcessInstanceIds(new LinkedHashSet<>(List.of("pi-a", "pi-b")));
        request.setProcessDefinitionId("invoice:3:abc");
        request.setTenantId("tenant-a");
        request.setTenantIdLike("tenant-%");
        request.setWithoutTenantId(false);

        FlowableDataResponse<FlowableHistoricActivityInstance> page = client().queryHistoricActivityInstances(
                request, 2, 25, "startTime", "desc").getBody();

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/query/historic-activity-instances");
        assertThat(query.get()).contains("start=2", "size=25", "sort=startTime", "order=desc");
        assertThat(contentType.get()).contains("application/json");
        assertThat(body.get()).contains("\"activityInstanceId\":\"act-1\"",
                        "\"activityId\":\"approveTask\"",
                        "\"activityName\":\"Approve invoice\"",
                        "\"activityType\":\"userTask\"",
                        "\"executionId\":\"exec-1\"",
                        "\"finished\":true",
                        "\"taskAssignee\":\"kermit\"",
                        "\"processInstanceId\":\"pi-1\"",
                        "\"processInstanceIds\":[\"pi-a\",\"pi-b\"]",
                        "\"processDefinitionId\":\"invoice:3:abc\"",
                        "\"tenantId\":\"tenant-a\"",
                        "\"tenantIdLike\":\"tenant-%\"",
                        "\"withoutTenantId\":false")
                .doesNotContain("unfinished");
        assertThat(page).isNotNull();
        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getData()).hasSize(1);
        FlowableHistoricActivityInstance activity = page.getData().getFirst();
        assertThat(activity.getId()).isEqualTo("act-1");
        assertThat(activity.getActivityId()).isEqualTo("approveTask");
        assertThat(activity.getActivityName()).isEqualTo("Approve invoice");
        assertThat(activity.getActivityType()).isEqualTo("userTask");
        assertThat(activity.getProcessDefinitionId()).isEqualTo("invoice:3:abc");
        assertThat(activity.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(activity.getExecutionId()).isEqualTo("exec-1");
        assertThat(activity.getTaskId()).isEqualTo("task-9");
        assertThat(activity.getCalledProcessInstanceId()).isEqualTo("called-1");
        assertThat(activity.getAssignee()).isEqualTo("kermit");
        assertThat(activity.getStartTime()).isEqualTo("2024-01-01T10:00:00Z");
        assertThat(activity.getEndTime()).isEqualTo("2024-01-02T10:00:00Z");
        assertThat(activity.getDurationInMillis()).isEqualTo(86400000L);
        assertThat(activity.getTenantId()).isEqualTo("tenant-a");
    }

    @Test
    @DisplayName("Runtime activity query uses POST /query/activity-instances with JSON body, paging params and response envelope")
    void givenRuntimeActivityQueryRequest_whenQueryActivityInstances_thenPostBodyQueryParamsAndResponseMapped()
            throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            query.set(exchange.getRequestURI().getRawQuery());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if ("POST".equals(exchange.getRequestMethod()) && "/query/activity-instances".equals(path)) {
                write(exchange, 200, """
                        {"data":[{"id":"act-1","activityId":"approveTask","activityName":"Approve invoice","activityType":"userTask","processDefinitionId":"invoice:3:abc","processInstanceId":"pi-1","executionId":"exec-1","tenantId":"tenant-a"}],"total":1,"start":0,"size":10}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableActivityInstanceQueryRequest request = new FlowableActivityInstanceQueryRequest();
        request.setActivityInstanceId("act-1");
        request.setActivityId("approveTask");
        request.setActivityName("Approve invoice");
        request.setActivityType("userTask");
        request.setExecutionId("exec-1");
        request.setFinished(false);
        request.setProcessInstanceId("pi-1");
        request.setProcessInstanceIds(new LinkedHashSet<>(List.of("pi-a", "pi-b")));
        request.setProcessDefinitionId("invoice:3:abc");
        request.setTenantId("tenant-a");

        FlowableDataResponse<FlowableHistoricActivityInstance> page = client().queryActivityInstances(
                request, 0, 10, "startTime", "asc").getBody();

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/query/activity-instances");
        assertThat(query.get()).contains("start=0", "size=10", "sort=startTime", "order=asc");
        assertThat(contentType.get()).contains("application/json");
        assertThat(body.get()).contains("\"activityInstanceId\":\"act-1\"",
                "\"activityId\":\"approveTask\"",
                "\"activityName\":\"Approve invoice\"",
                "\"activityType\":\"userTask\"",
                "\"executionId\":\"exec-1\"",
                "\"finished\":false",
                "\"processInstanceId\":\"pi-1\"",
                "\"processInstanceIds\":[\"pi-a\",\"pi-b\"]",
                "\"processDefinitionId\":\"invoice:3:abc\"",
                "\"tenantId\":\"tenant-a\"");
        assertThat(page).isNotNull();
        assertThat(page.getData()).hasSize(1);
        FlowableHistoricActivityInstance activity = page.getData().getFirst();
        assertThat(activity.getId()).isEqualTo("act-1");
        assertThat(activity.getActivityId()).isEqualTo("approveTask");
        assertThat(activity.getActivityType()).isEqualTo("userTask");
        assertThat(activity.getTenantId()).isEqualTo("tenant-a");
    }

    @Test
    @DisplayName("Execution query uses POST /query/executions with JSON body, paging params and response envelope")
    void givenExecutionQueryRequest_whenQueryExecutions_thenPostBodyQueryParamsAndResponseMapped() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawPath = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = server((exchange, path) -> {
            method.set(exchange.getRequestMethod());
            rawPath.set(exchange.getRequestURI().getRawPath());
            query.set(exchange.getRequestURI().getRawQuery());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if ("POST".equals(exchange.getRequestMethod()) && "/query/executions".equals(path)) {
                write(exchange, 200, """
                        {"data":[{"id":"exec-1","parentId":"exec-parent","superExecutionId":"exec-super","processInstanceId":"pi-1","suspended":true,"activityId":"subProcess","tenantId":"tenant-a"}],"total":1,"start":1,"size":5}
                        """);
                return;
            }
            write(exchange, 404, "{\"message\":\"Not found\"}");
        });

        FlowableExecutionQueryRequest request = new FlowableExecutionQueryRequest();
        request.setId("exec-1");
        request.setProcessInstanceId("pi-1");
        request.setActivityId("subProcess");
        request.setParentId("exec-parent");
        request.setProcessDefinitionId("invoice:3:abc");
        request.setProcessDefinitionKey("invoice");
        request.setTenantId("tenant-a");

        FlowableDataResponse<FlowableExecution> page = client().queryExecutions(
                request, 1, 5, "id", "asc").getBody();

        assertThat(method.get()).isEqualTo("POST");
        assertThat(rawPath.get()).isEqualTo("/query/executions");
        assertThat(query.get()).contains("start=1", "size=5", "sort=id", "order=asc");
        assertThat(contentType.get()).contains("application/json");
        assertThat(body.get()).contains("\"id\":\"exec-1\"",
                "\"processInstanceId\":\"pi-1\"",
                "\"activityId\":\"subProcess\"",
                "\"parentId\":\"exec-parent\"",
                "\"processDefinitionId\":\"invoice:3:abc\"",
                "\"processDefinitionKey\":\"invoice\"",
                "\"tenantId\":\"tenant-a\"");
        assertThat(page).isNotNull();
        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getData()).hasSize(1);
        FlowableExecution execution = page.getData().getFirst();
        assertThat(execution.getId()).isEqualTo("exec-1");
        assertThat(execution.getParentId()).isEqualTo("exec-parent");
        assertThat(execution.getSuperExecutionId()).isEqualTo("exec-super");
        assertThat(execution.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(execution.getSuspended()).isTrue();
        assertThat(execution.getActivityId()).isEqualTo("subProcess");
        assertThat(execution.getTenantId()).isEqualTo("tenant-a");
    }

    private FlowableProcessApiClient client() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        RequestInterceptor basic = template -> template.header("Authorization", "Basic " + Base64.getEncoder()
                .encodeToString("admin:admin-dev-password".getBytes(StandardCharsets.UTF_8)));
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
