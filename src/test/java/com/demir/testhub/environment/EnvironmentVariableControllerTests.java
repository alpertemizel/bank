package com.demir.testhub.environment;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.crypto.SecretCipher;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ortam değişkenleri (V19): PUT /api/projects/{p}/environments/{id}/variables ile kaydetme, gizli değerlerin
 * şifreli saklanıp hiçbir yanıtta görünmemesi ve testte {{env.x}} / {{secret.x}} kullanımı.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class EnvironmentVariableControllerTests {

    private static final String API_KEY = "sk-dev-0123456789abcdef";

    private static HttpServer server;
    private static final AtomicReference<String> receivedBody = new AtomicReference<>();
    private static final AtomicReference<String> receivedApiKey = new AtomicReference<>();

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final JdbcTemplate jdbc;
    private final SecretCipher secretCipher;

    private Project payHub;
    private Environment dev;
    private Environment test;

    @Autowired
    EnvironmentVariableControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                                       EnvironmentRepository environmentRepository, JdbcTemplate jdbc,
                                       SecretCipher secretCipher) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.jdbc = jdbc;
        this.secretCipher = secretCipher;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        // Gelen gövdeyi ve X-Api-Key başlığını yanıtta geri yansıtır ("echo"): sızıntı olursa yanıtta görünür.
        server.createContext("/echo", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            receivedBody.set(body);
            receivedApiKey.set(exchange.getRequestHeaders().getFirst("X-Api-Key"));
            respond(exchange, "{\"received\": " + body + ", \"apiKey\": \"" + receivedApiKey.get() + "\"}");
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    private static void respond(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @BeforeEach
    void setUp() {
        projectRepository.deleteAll();
        receivedBody.set(null);
        receivedApiKey.set(null);
        payHub = projectRepository.save(new Project("PayHub", null));
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        dev = environmentRepository.save(new Environment(payHub, "DEV", baseUrl));
        test = environmentRepository.save(new Environment(payHub, "TEST", baseUrl));
    }

    @Test
    void savesPlainAndSecretVariablesSecretOnlyEncrypted() {
        MvcTestResult result = putVariables(dev.getId(), """
                {"variables": [
                  {"name": "currency", "value": "KGS", "secret": false},
                  {"name": "apiKey", "value": "%s", "secret": true}
                ]}""".formatted(API_KEY));

        assertThat(result).hasStatusOk();
        // Ada göre sıralı: apiKey, currency. Gizli değişkenin değeri yanıtta yok (null).
        assertThat(result).bodyJson().extractingPath("$.variables[0].name").isEqualTo("apiKey");
        assertThat(result).bodyJson().extractingPath("$.variables[0].secret").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.variables[0].value").isNull();
        assertThat(result).bodyJson().extractingPath("$.variables[1].value").isEqualTo("KGS");
        assertThat(result).bodyText().doesNotContain(API_KEY);

        String stored = storedValue(dev.getId(), "apiKey");
        assertThat(stored).startsWith("v1:").doesNotContain(API_KEY);
        assertThat(secretCipher.decrypt(stored)).isEqualTo(API_KEY);
        assertThat(storedValue(dev.getId(), "currency")).isEqualTo("KGS");

        // Ortam listesi de değişkenleri gösterir, gizli değeri göstermez.
        MvcTestResult list = mvc.get().uri("/api/projects/{p}/environments", payHub.getId()).exchange();
        assertThat(list).bodyJson().extractingPath("$[?(@.name == 'DEV')].variables[*].name").asArray()
                .containsExactly("apiKey", "currency");
        assertThat(list).bodyText().doesNotContain(API_KEY);
    }

    @Test
    void secretWithoutValueKeepsTheStoredOne() {
        putVariables(dev.getId(), """
                {"variables": [{"name": "apiKey", "value": "%s", "secret": true}]}""".formatted(API_KEY));
        String before = storedValue(dev.getId(), "apiKey");

        // Ekran gizli değeri bilmez; düzenlerken değeri boş gönderir. Kayıtlı değer korunmalı.
        MvcTestResult result = putVariables(dev.getId(), """
                {"variables": [{"name": "apiKey", "value": "", "secret": true},
                               {"name": "currency", "value": "USD", "secret": false}]}""");

        assertThat(result).hasStatusOk();
        assertThat(storedValue(dev.getId(), "apiKey")).isEqualTo(before);
        // Listede olmayan değişken silinir.
        putVariables(dev.getId(), """
                {"variables": [{"name": "currency", "value": "USD", "secret": false}]}""");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM environment_variable WHERE environment_id = ?",
                Integer.class, dev.getId())).isEqualTo(1);
    }

    @Test
    void rejectsInvalidVariables() {
        assertThat(putVariables(dev.getId(), """
                {"variables": [{"name": "apiKey", "value": "", "secret": true}]}"""))
                .hasStatus(HttpStatus.BAD_REQUEST).bodyJson().extractingPath("$.detail").asString().contains("Gizli değişkenin değeri girilmeli");
        // Adı sır gibi olan değişken düz metin saklanamaz.
        assertThat(putVariables(dev.getId(), """
                {"variables": [{"name": "testPassword", "value": "x", "secret": false}]}"""))
                .hasStatus(HttpStatus.BAD_REQUEST).bodyJson().extractingPath("$.detail").asString().contains("{{secret.testPassword}}");
        assertThat(putVariables(dev.getId(), """
                {"variables": [{"name": "currency", "value": "a", "secret": false},
                               {"name": "Currency", "value": "b", "secret": false}]}"""))
                .hasStatus(HttpStatus.BAD_REQUEST).bodyJson().extractingPath("$.detail").asString().contains("iki kez");
        assertThat(putVariables(dev.getId(), """
                {"variables": [{"name": "döviz", "value": "a", "secret": false}]}"""))
                .hasStatus(HttpStatus.BAD_REQUEST).bodyJson().extractingPath("$.detail").asString().contains("Geçersiz değişken adı");
        // Başka projenin ortamı: 404.
        Project other = projectRepository.save(new Project("Titan", null));
        assertThat(mvc.put().uri("/api/projects/{p}/environments/{e}/variables", other.getId(), dev.getId())
                .contentType(MediaType.APPLICATION_JSON).content("{\"variables\": []}").exchange())
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void testUsesEnvironmentValuesAndMasksSecrets() {
        putVariables(dev.getId(), """
                {"variables": [{"name": "currency", "value": "KGS", "secret": false},
                               {"name": "limit", "value": "1000", "secret": false},
                               {"name": "apiKey", "value": "%s", "secret": true}]}""".formatted(API_KEY));
        putVariables(test.getId(), """
                {"variables": [{"name": "currency", "value": "USD", "secret": false},
                               {"name": "limit", "value": "5", "secret": false},
                               {"name": "apiKey", "value": "sk-test-9876543210", "secret": true}]}""");
        // Kimlik bilgisi başlığı değil sıradan bir başlık: maskeyi başlık adı değil {{secret.x}} sağlamalı.
        long testCaseId = createTest("""
                {"name": "Ortamla", "method": "POST", "path": "/echo",
                 "headers": [{"name": "X-Api-Key", "value": "{{secret.apiKey}}"}],
                 "body": "{\\"currency\\": \\"{{env.currency}}\\", \\"limit\\": \\"{{env.limit}}\\", \\"run\\": \\"{{run.id}}\\"}",
                 "assertions": [{"type": "JSON_PATH", "target": "$.received.currency", "operator": "EQUALS",
                                 "expected": "{{env.currency}}"}]}""");

        MvcTestResult onDev = run(testCaseId, dev.getId());

        assertThat(onDev).hasStatusOk();
        assertThat(onDev).bodyJson().extractingPath("$.passed").isEqualTo(true);
        // Ortam değişkenleri metin: "1000" tırnaklı kalır. run.id sayı.
        assertThat(receivedBody.get()).matches("\\{\"currency\": \"KGS\", \"limit\": \"1000\", \"run\": \\d+}");
        assertThat(receivedApiKey.get()).isEqualTo(API_KEY);
        // Hedef servis anahtarı yanıtında geri yansıttı; sonuçta maskeli olmalı.
        assertThat(onDev).bodyText().doesNotContain(API_KEY).contains("****");

        MvcTestResult onTest = run(testCaseId, test.getId());

        assertThat(onTest).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(receivedBody.get()).startsWith("{\"currency\": \"USD\"");
        assertThat(receivedApiKey.get()).isEqualTo("sk-test-9876543210");
        assertThat(onTest).bodyText().doesNotContain("sk-test-9876543210");
    }

    @Test
    void missingEnvironmentVariableIsReportedBeforeRunning() {
        putVariables(dev.getId(), """
                {"variables": [{"name": "apiKey", "value": "%s", "secret": true}]}""".formatted(API_KEY));
        long testCaseId = createTest("""
                {"name": "Eksik", "method": "POST", "path": "/echo",
                 "headers": [{"name": "X-Api-Key", "value": "{{env.apiKey}}"}],
                 "body": "{\\"currency\\": \\"{{env.currency}}\\"}"}""");

        MvcTestResult result = run(testCaseId, dev.getId());

        // İstek hiç gönderilmeden 400; gizli değişkeni env. ile yazan kullanıcıya doğru yazım söylenir.
        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST).bodyJson().extractingPath("$.detail").asString()
                .contains("'PayHub' API'sinin DEV ortamında tanımlı değil")
                .contains("{{env.currency}}")
                .contains("{{secret.apiKey}} olarak kullanın");
        assertThat(receivedBody.get()).isNull();
    }

    @Test
    void invalidPlaceholderIsRejectedWhenSavingTheTest() {
        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-cases", payHub.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Hatalı", "method": "GET", "path": "/echo",
                         "headers": [{"name": "X-Currency", "value": "{{envv.currency}}"}]}""")
                .exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST).bodyJson().extractingPath("$.detail").asString().contains("bilinmeyen kapsam 'envv'");
        assertThat(mvc.post().uri("/api/projects/{p}/test-cases", payHub.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Hatalı", "method": "GET", "path": "/echo",
                         "queryParams": [{"name": "n", "value": "{{fn.randomInt(9, 1)}}"}]}""")
                .exchange())
                .hasStatus(HttpStatus.BAD_REQUEST).bodyJson().extractingPath("$.detail").asString().contains("en küçük değer");
    }

    private MvcTestResult putVariables(long environmentId, String json) {
        return mvc.put().uri("/api/projects/{p}/environments/{e}/variables", payHub.getId(), environmentId)
                .contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    private long createTest(String json) {
        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-cases", payHub.getId())
                .contentType(MediaType.APPLICATION_JSON).content(json).exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }

    private MvcTestResult run(long testCaseId, long environmentId) {
        return mvc.post().uri("/api/projects/{p}/test-cases/{id}/run", payHub.getId(), testCaseId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environmentId\": " + environmentId + ", \"variables\": {}}")
                .exchange();
    }

    private String storedValue(long environmentId, String name) {
        return jdbc.queryForObject("SELECT value FROM environment_variable WHERE environment_id = ? AND name = ?",
                String.class, environmentId, name);
    }
}
