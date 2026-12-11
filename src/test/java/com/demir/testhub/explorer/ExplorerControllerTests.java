package com.demir.testhub.explorer;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentRepository;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * API Explorer'ın uçtan uca testi.
 *
 * Gerçek bir hedef API yerine JDK'nın içindeki küçük HTTP sunucusunu (com.sun.net.httpserver) 127.0.0.1'de
 * açıyoruz. Bu yüzden testte allowlist'e 127.0.0.1'i ve loopback iznini ekliyoruz (properties).
 * Farklı ayarlar Spring'in ayrı bir context (ve ayrı bir PostgreSQL container'ı) açmasına yol açar;
 * biraz yavaş ama diğer testlerin ayarlarını bozmaz.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true",
        "testhub.outbound.response-timeout=1s",
        "testhub.outbound.max-response-size=1KB"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ExplorerControllerTests {

    private static final String TOKEN = "test-token-1234567890-abcd";

    private static HttpServer server;
    // Sahte sunucunun aldığı son Authorization / Content-Type başlıkları ve gövde.
    // AtomicReference: sunucu başka bir thread'de çalışıyor; değeri thread'ler arasında güvenle paylaşır.
    private static final AtomicReference<String> receivedAuthorization = new AtomicReference<>();
    private static final AtomicReference<String> receivedContentType = new AtomicReference<>();
    private static final AtomicReference<String> receivedBody = new AtomicReference<>();

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;

    private Project payHub;
    private Environment dev;

    @Autowired
    ExplorerControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                            EnvironmentRepository environmentRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
    }

    // @BeforeAll: sınıftaki tüm testlerden önce BİR KEZ çalışır (static olmalı).
    @BeforeAll
    static void startServer() throws IOException {
        // Port 0: işletim sistemi boş bir port seçer; başka bir programla çakışmaz.
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        // Varsayılan tek thread'dir; yavaş yanıt testi diğer istekleri bekletmesin.
        server.setExecutor(Executors.newCachedThreadPool());

        // Gelen isteği metin olarak geri yansıtır ("echo").
        server.createContext("/echo", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            receivedAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            receivedContentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            receivedBody.set(body);
            String text = "method=" + exchange.getRequestMethod()
                    + "\npath=" + exchange.getRequestURI().getRawPath()
                    + "\nquery=" + exchange.getRequestURI().getRawQuery()
                    + "\nauthorization=" + exchange.getRequestHeaders().getFirst("Authorization")
                    + "\nbody=" + body;
            respond(exchange, 200, "text/plain; charset=utf-8", text.getBytes(StandardCharsets.UTF_8));
        });
        server.createContext("/missing", exchange ->
                respond(exchange, 404, "application/json", "{\"error\":\"not found\"}".getBytes(StandardCharsets.UTF_8)));
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", "http://169.254.169.254/latest/meta-data");
            respond(exchange, 302, "text/plain", new byte[0]);
        });
        server.createContext("/big", exchange -> respond(exchange, 200, "text/plain", "x".repeat(5000).getBytes()));
        server.createContext("/image", exchange -> respond(exchange, 200, "image/png", new byte[]{(byte) 0x89, 'P', 'N', 'G'}));
        server.createContext("/slow", exchange -> {
            try {
                Thread.sleep(3000);
                respond(exchange, 200, "text/plain", "late".getBytes());
            } catch (InterruptedException | IOException ignored) {
                // İstemci beklemeyi bıraktı; bağlantı kapanmış olabilir.
            }
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    private static void respond(HttpExchange exchange, int status, String contentType, byte[] body) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", contentType);
        // Gövde boşsa -1: "gövde yok" demek.
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    @BeforeEach
    void setUp() {
        environmentRepository.deleteAll();
        projectRepository.deleteAll();
        receivedAuthorization.set(null);
        receivedContentType.set(null);
        receivedBody.set(null);
        payHub = projectRepository.save(new Project("PayHub", null));
        dev = environmentRepository.save(new Environment(payHub, "DEV", "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @Test
    void encodesPathAndQueryParams() {
        MvcTestResult result = send("""
                {"environmentId": %d, "method": "get", "path": "/echo/{id}",
                 "pathParams": {"id": "a/b c"},
                 "queryParams": [{"name": "q", "value": "x&y={z}"}, {"name": "q", "value": "2"}]}
                """.formatted(dev.getId()));

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(200);
        assertThat(result).bodyJson().extractingPath("$.method").isEqualTo("GET");
        // "/" ve boşluk path'in yapısını bozmadan kodlanmalı; "&", "=" ve süslü parantezler de query'yi bozmamalı.
        assertThat(result).bodyJson().extractingPath("$.body").asString()
                .contains("path=/echo/a%2Fb%20c")
                .contains("query=q=x%26y%3D%7Bz%7D&q=2");
    }

    @Test
    void addsBearerCredentialAndMasksItInResponse() {
        saveCredential("""
                {"authType": "BEARER", "secret": "%s"}
                """.formatted(TOKEN));

        MvcTestResult result = send("""
                {"environmentId": %d, "method": "GET", "path": "/echo"}
                """.formatted(dev.getId()));

        assertThat(result).hasStatusOk();
        // Hedef sunucu token'ı gerçekten aldı...
        assertThat(receivedAuthorization.get()).isEqualTo("Bearer " + TOKEN);
        // ...ama ekrana giden yanıtın hiçbir yerinde (gönderilen başlıklar, geri yansıtılan gövde) yok.
        assertThat(result).bodyText().doesNotContain(TOKEN);
        assertThat(result).bodyJson().extractingPath("$.requestHeaders[?(@.name == 'Authorization')].value")
                .asArray().containsExactly("****");
        assertThat(result).bodyJson().extractingPath("$.body").asString().contains("authorization=Bearer ****");
    }

    @Test
    void addsBasicCredential() {
        saveCredential("""
                {"authType": "BASIC", "username": "tester", "secret": "parola-123"}
                """);

        assertThat(send("""
                {"environmentId": %d, "method": "GET", "path": "/echo"}
                """.formatted(dev.getId()))).hasStatusOk().bodyText().doesNotContain("parola-123");
        String expected = Base64.getEncoder().encodeToString("tester:parola-123".getBytes(StandardCharsets.UTF_8));
        assertThat(receivedAuthorization.get()).isEqualTo("Basic " + expected);
    }

    @Test
    void userHeaderOverridesCredential() {
        saveCredential("""
                {"authType": "BEARER", "secret": "%s"}
                """.formatted(TOKEN));

        send("""
                {"environmentId": %d, "method": "GET", "path": "/echo",
                 "headers": [{"name": "authorization", "value": "Bearer wrong"}]}
                """.formatted(dev.getId()));

        assertThat(receivedAuthorization.get()).isEqualTo("Bearer wrong");
    }

    @Test
    void postBodyDefaultsToJson() {
        MvcTestResult result = send("""
                {"environmentId": %d, "method": "POST", "path": "/echo", "body": "{\\"amount\\": 100}"}
                """.formatted(dev.getId()));

        assertThat(result).hasStatusOk();
        assertThat(receivedContentType.get()).isEqualTo("application/json");
        assertThat(receivedBody.get()).isEqualTo("{\"amount\": 100}");
    }

    @Test
    void upstreamErrorStatusIsAResultNotAnError() {
        MvcTestResult result = send("""
                {"environmentId": %d, "method": "GET", "path": "/missing"}
                """.formatted(dev.getId()));

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(404);
        assertThat(result).bodyJson().extractingPath("$.body").isEqualTo("{\"error\":\"not found\"}");
    }

    @Test
    void redirectsAreNotFollowed() {
        MvcTestResult result = send("""
                {"environmentId": %d, "method": "GET", "path": "/redirect"}
                """.formatted(dev.getId()));

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(302);
    }

    @Test
    void largeBodyIsTruncated() {
        MvcTestResult result = send("""
                {"environmentId": %d, "method": "GET", "path": "/big"}
                """.formatted(dev.getId()));

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.bodyTruncated").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.bodySize").isEqualTo(1024);
    }

    @Test
    void binaryBodyIsNotReturnedAsText() {
        MvcTestResult result = send("""
                {"environmentId": %d, "method": "GET", "path": "/image"}
                """.formatted(dev.getId()));

        assertThat(result).bodyJson().extractingPath("$.binaryBody").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.body").isNull();
        assertThat(result).bodyJson().extractingPath("$.bodySize").isEqualTo(4);
    }

    @Test
    void slowUpstreamReturns504() {
        assertThat(send("""
                {"environmentId": %d, "method": "GET", "path": "/slow"}
                """.formatted(dev.getId()))).hasStatus(HttpStatus.GATEWAY_TIMEOUT);
    }

    @Test
    void closedPortReturns502() throws IOException {
        int closedPort;
        // Boş bir port alıp hemen kapatıyoruz: o portta dinleyen kimse kalmıyor.
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        }
        Environment down = environmentRepository.save(new Environment(payHub, "TEST", "http://127.0.0.1:" + closedPort));

        assertThat(send("""
                {"environmentId": %d, "method": "GET", "path": "/echo"}
                """.formatted(down.getId()))).hasStatus(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void environmentOutsideAllowlistReturns400() {
        // Kayıt anında izinliydi ama allowlist sonradan değişti: istek anında yine kontrol edilmeli.
        Environment other = environmentRepository.save(new Environment(payHub, "UAT", "https://payhub-uat.demir.local"));

        assertThat(send("""
                {"environmentId": %d, "method": "GET", "path": "/echo"}
                """.formatted(other.getId()))).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void invalidRequestsReturn400() {
        // Eksik path parametresi
        assertThat(send("""
                {"environmentId": %d, "method": "GET", "path": "/echo/{id}"}
                """.formatted(dev.getId()))).hasStatus(HttpStatus.BAD_REQUEST);
        // Path'e query yazmak
        assertThat(send("""
                {"environmentId": %d, "method": "GET", "path": "/echo?x=1"}
                """.formatted(dev.getId()))).hasStatus(HttpStatus.BAD_REQUEST);
        // Başka bir host'a kaçmaya çalışan path
        assertThat(send("""
                {"environmentId": %d, "method": "GET", "path": "@evil.example.com/x"}
                """.formatted(dev.getId()))).hasStatus(HttpStatus.BAD_REQUEST);
        // Başlık değerinde satır sonu (header injection)
        assertThat(send("""
                {"environmentId": %d, "method": "GET", "path": "/echo",
                 "headers": [{"name": "X-A", "value": "1\\r\\nX-Admin: true"}]}
                """.formatted(dev.getId()))).hasStatus(HttpStatus.BAD_REQUEST);
        // İstemcinin yönettiği başlık
        assertThat(send("""
                {"environmentId": %d, "method": "GET", "path": "/echo",
                 "headers": [{"name": "Host", "value": "evil.example.com"}]}
                """.formatted(dev.getId()))).hasStatus(HttpStatus.BAD_REQUEST);
        // GET + gövde, desteklenmeyen method
        assertThat(send("""
                {"environmentId": %d, "method": "GET", "path": "/echo", "body": "x"}
                """.formatted(dev.getId()))).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(send("""
                {"environmentId": %d, "method": "TRACE", "path": "/echo"}
                """.formatted(dev.getId()))).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void environmentOfAnotherProjectReturns404() {
        Project titan = projectRepository.save(new Project("Titan", null));

        assertThat(mvc.post().uri("/api/projects/{p}/explorer/send", titan.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"environmentId": %d, "method": "GET", "path": "/echo"}
                        """.formatted(dev.getId())))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    private MvcTestResult send(String json) {
        return mvc.post().uri("/api/projects/{p}/explorer/send", payHub.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
    }

    private void saveCredential(String json) {
        assertThat(mvc.put().uri("/api/projects/{p}/environments/{id}/credential", payHub.getId(), dev.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)).hasStatusOk();
    }
}
