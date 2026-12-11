package com.demir.testhub.outbound;

import com.demir.testhub.common.BadRequestException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * DNS aşamasındaki SSRF kontrolünün birim testi (Spring yok).
 *
 * "localhost" bir alan adıdır, IP değil: UrlGuard.validate() onu DNS'e sormadan reddedemez.
 * localhost'un 127.0.0.1'e çözüldüğü ancak bağlantı kurulurken anlaşılır; bu test, o anda
 * GuardedDnsResolver'ın isteği durdurduğunu doğrular (DNS rebinding'e karşı koruma da bu adım).
 */
class OutboundHttpClientTests {

    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void blocksHostThatResolvesToLoopback() throws IOException {
        try (OutboundHttpClient client = new OutboundHttpClient(
                new UrlGuard(new OutboundProperties(List.of("localhost"), false)),
                new OutboundProperties(List.of("localhost"), false))) {

            assertThatThrownBy(() -> client.send(get()))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessageContaining("loopback");
        }
    }

    @Test
    void allowsLoopbackWhenEnabled() throws IOException {
        OutboundProperties properties = new OutboundProperties(List.of("localhost"), true);
        try (OutboundHttpClient client = new OutboundHttpClient(new UrlGuard(properties), properties)) {
            assertThat(client.send(get()).status()).isEqualTo(204);
        }
    }

    private OutboundRequest get() {
        return new OutboundRequest("GET", URI.create("http://localhost:" + server.getAddress().getPort() + "/"),
                List.of(), null);
    }
}
