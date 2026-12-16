/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport;

import com.sun.net.httpserver.HttpServer;
import feign.Client;
import feign.Contract;
import feign.RequestLine;
import feign.Retryer;
import feign.codec.Decoder;
import feign.codec.Encoder;
import feign.codec.ErrorDecoder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.FeignClientProperties;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FeignClientProviderErrorDecoderTest {

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Camunda decoder is used only by Camunda clients")
    void givenTwoDecoders_whenClientsCall_thenEachUsesItsOwnDecoder() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/boom", exchange -> {
            byte[] body = "no".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(400, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort();

        ErrorDecoder camundaDecoder = (methodKey, response) -> new IllegalStateException("camunda");
        ErrorDecoder flowableDecoder = (methodKey, response) -> new IllegalArgumentException("flowable");
        FeignClientProvider provider = provider(camundaDecoder);

        ProbeClient camundaClient = provider.createCamundaClient(new FeignClientCreationContext<>(ProbeClient.class).setUrl(url));
        ProbeClient flowableClient = provider.createClient(new FeignClientCreationContext<>(ProbeClient.class)
                .setUrl(url)
                .setErrorDecoder(flowableDecoder));
        ProbeClient undecoded = provider.createClient(new FeignClientCreationContext<>(ProbeClient.class).setUrl(url));

        assertThatThrownBy(camundaClient::boom).isInstanceOf(IllegalStateException.class).hasMessage("camunda");
        assertThatThrownBy(flowableClient::boom).isInstanceOf(IllegalArgumentException.class).hasMessage("flowable");
        assertThatThrownBy(undecoded::boom).isInstanceOf(feign.FeignException.class);
    }

    private static FeignClientProvider provider(ErrorDecoder camundaDecoder) {
        FeignClientProperties properties = mock(FeignClientProperties.class);
        when(properties.getDefaultConfig()).thenReturn("default");
        when(properties.getConfig()).thenReturn(Map.of());
        Encoder encoder = (object, bodyType, template) -> {
        };
        Decoder decoder = (response, type) -> null;
        return new FeignClientProvider(encoder, decoder, new Retryer.Default(1, 1, 1), camundaDecoder,
                new Contract.Default(), new Client.Default(null, null), properties);
    }

    interface ProbeClient {
        @RequestLine("GET /boom")
        String boom();
    }
}
