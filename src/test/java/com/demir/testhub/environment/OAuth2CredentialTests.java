package com.demir.testhub.environment;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.outbound.OutboundHttpClient;
import com.demir.testhub.outbound.UrlGuard;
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
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OAuth2 client credentials kimlik bilgisinin uçtan uca testi.
 *
 * 127.0.0.1'de iki uç noktalı sahte bir sunucu açıyoruz:
 * - /token: sahte yetkilendirme sunucusu. Yanıtı her test kendisi ayarlar (tokenStatus / tokenBody).
 * - /echo:  test edilen API; aldığı Authorization başlığını gövdede geri yansıtır.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OAuth2CredentialTests {

    private static final String CLIENT_SECRET = "client-secret-0123456789";
    private static final String ACCESS_TOKEN = "access-token-abcdefghij-wxyz";

    private static HttpServer server;
    private static final AtomicInteger tokenRequests = new AtomicInteger();
    private static final AtomicReference<String> tokenAuthorization = new AtomicReference<>();
    private static final AtomicReference<String> tokenContentType = new AtomicReference<>();
    private static final AtomicReference<String> tokenRequestBody = new AtomicReference<>();
    private static final AtomicReference<String> echoAuthorization = new AtomicReference<>();
    // Sahte token sunucusunun vereceği yanıt; testler değiştirebilir.
    private static volatile int tokenStatus;
    private static volatile String tokenBody;

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final JdbcTemplate jdbc;
    private final UrlGuard urlGuard;
    private final OutboundHttpClient httpClient;
    private final JsonMapper jsonMapper;

    private Project payHub;
    private Environment dev;

    @Autowired
    OAuth2CredentialTests(MockMvcTester mvc, ProjectRepository projectRepository,
                          EnvironmentRepository environmentRepository, JdbcTemplate jdbc, UrlGuard urlGuard,
                          OutboundHttpClient httpClient, JsonMapper jsonMapper) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.jdbc = jdbc;
        this.urlGuard = urlGuard;
        this.httpClient = httpClient;
        this.jsonMapper = jsonMapper;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/token", exchange -> {
            tokenRequests.incrementAndGet();
            tokenAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            tokenContentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            tokenRequestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, tokenStatus, tokenBody);
        });
        server.createContext("/echo", exchange -> {
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            echoAuthorization.set(authorization);
            respond(exchange, 200, "{\"authorization\": \"" + authorization + "\"}");
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @BeforeEach
    void setUp() {
        environmentRepository.deleteAll();
        projectRepository.deleteAll();
        tokenRequests.set(0);
        tokenAuthorization.set(null);
        tokenContentType.set(null);
        tokenRequestBody.set(null);
        echoAuthorization.set(null);
        tokenStatus = 200;
        tokenBody = """
                {"access_token": "%s", "token_type": "Bearer", "expires_in": 3600, "scope": "payments.read"}
                """.formatted(ACCESS_TOKEN);
        payHub = projectRepository.save(new Project("PayHub", null));
        dev = environmentRepository.save(new Environment(payHub, "DEV", baseUrl()));
    }

    // --- Kaydetme kuralları ---

    @Test
    void saveStoresClientAndMasksSecret() {
        MvcTestResult result = saveOAuth2("payments.read   payments.write ");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.credential.authType").isEqualTo("OAUTH2_CLIENT_CREDENTIALS");
        assertThat(result).bodyJson().extractingPath("$.credential.username").isEqualTo("testhub-client");
        assertThat(result).bodyJson().extractingPath("$.credential.tokenUrl").isEqualTo(baseUrl() + "/token");
        // Fazla boşluklar teke indirildi.
        assertThat(result).bodyJson().extractingPath("$.credential.scope").isEqualTo("payments.read payments.write");
        // Client secret bir şifre gibi: hiçbir karakteri gösterilmez.
        assertThat(result).bodyJson().extractingPath("$.credential.maskedSecret").isEqualTo("****");
        assertThat(result).bodyText().doesNotContain(CLIENT_SECRET);
        assertThat(jdbc.queryForObject("SELECT auth_secret_encrypted FROM environment WHERE id = ?",
                String.class, dev.getId())).startsWith("v1:").doesNotContain(CLIENT_SECRET);
    }

    @Test
    void tokenUrlAndClientIdAreRequired() {
        assertThat(put("""
                {"authType": "OAUTH2_CLIENT_CREDENTIALS", "username": "c", "secret": "s"}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(put("""
                {"authType": "OAUTH2_CLIENT_CREDENTIALS", "tokenUrl": "%s/token", "secret": "s"}
                """.formatted(baseUrl()))).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void tokenUrlMustBeInAllowlist() {
        MvcTestResult result = put("""
                {"authType": "OAUTH2_CLIENT_CREDENTIALS", "username": "c", "secret": "s",
                 "tokenUrl": "https://login.example.com/token"}
                """);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void invalidScopeReturns400() {
        assertThat(saveOAuth2("payments\"read")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void switchingToBearerClearsOAuth2Fields() {
        saveOAuth2(null);

        MvcTestResult result = put("""
                {"authType": "BEARER", "secret": "some-bearer-token"}
                """);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.credential.tokenUrl").isNull();
        assertThat(result).bodyJson().extractingPath("$.credential.username").isNull();
    }

    // --- Token alma ve kullanma ---

    @Test
    void explorerFetchesTokenAndSendsBearer() {
        saveOAuth2("payments.read");

        MvcTestResult result = send();

        assertThat(result).hasStatusOk();
        // Token sunucusuna standart istek gitti...
        String basic = Base64.getEncoder().encodeToString(
                ("testhub-client:" + CLIENT_SECRET).getBytes(StandardCharsets.UTF_8));
        assertThat(tokenAuthorization.get()).isEqualTo("Basic " + basic);
        assertThat(tokenContentType.get()).isEqualTo("application/x-www-form-urlencoded");
        assertThat(tokenRequestBody.get()).isEqualTo("grant_type=client_credentials&scope=payments.read");
        // ...ve alınan token hedef API'ye Bearer olarak gitti.
        assertThat(echoAuthorization.get()).isEqualTo("Bearer " + ACCESS_TOKEN);
        // Hedef API token'ı geri yansıttı ama ekrana maskeli geliyor.
        assertThat(result).bodyText().doesNotContain(ACCESS_TOKEN).doesNotContain(CLIENT_SECRET);
    }

    @Test
    void tokenIsCachedBetweenRequests() {
        saveOAuth2(null);

        assertThat(send()).hasStatusOk();
        assertThat(send()).hasStatusOk();

        assertThat(tokenRequests.get()).isEqualTo(1);
        // Scope yoksa gövdede de yok.
        assertThat(tokenRequestBody.get()).isEqualTo("grant_type=client_credentials");
    }

    @Test
    void changingCredentialFetchesNewToken() {
        saveOAuth2(null);
        send();

        saveOAuth2("payments.write");
        send();

        assertThat(tokenRequests.get()).isEqualTo(2);
        assertThat(tokenRequestBody.get()).endsWith("scope=payments.write");
    }

    @Test
    void tokenServerErrorReturns502WithErrorCodeOnly() {
        saveOAuth2(null);
        tokenStatus = 401;
        tokenBody = """
                {"error": "invalid_client", "error_description": "secret %s is wrong"}
                """.formatted(CLIENT_SECRET);

        MvcTestResult result = send();

        assertThat(result).hasStatus(HttpStatus.BAD_GATEWAY);
        assertThat(result).bodyJson().extractingPath("$.detail")
                .isEqualTo("Token alınamadı: token adresi HTTP 401 döndü (invalid_client)");
        assertThat(result).bodyText().doesNotContain(CLIENT_SECRET);
        // Token alınamadıysa hedef API'ye hiç gidilmedi.
        assertThat(echoAuthorization.get()).isNull();
    }

    @Test
    void responseWithoutAccessTokenReturns502() {
        saveOAuth2(null);
        tokenBody = "<html>login</html>";

        assertThat(send()).hasStatus(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void testRunWithFailingTokenIsAFailedResultNotAnError() {
        saveOAuth2(null);
        tokenStatus = 500;
        tokenBody = "";
        Long testCaseId = jdbc.queryForObject("""
                INSERT INTO test_case (project_id, name, http_method, path, path_params, query_params, headers,
                                       assertions, extractions, regression_enabled, regression_ignore_paths,
                                       created_at, updated_at)
                VALUES (?, 'echo', 'GET', '/echo', '{}', '[]', '[]', '[]', '[]', false, '[]', now(), now())
                RETURNING id
                """, Long.class, payHub.getId());

        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-cases/{id}/run", payHub.getId(), testCaseId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"environmentId": %d}
                        """.formatted(dev.getId()))
                .exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.error").asString().contains("Token alınamadı");
    }

    // --- Token denemesi ---

    @Test
    void tokenTestReturnsMaskedToken() {
        saveOAuth2(null);

        MvcTestResult result = tokenTest();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.maskedToken").isEqualTo("****wxyz");
        assertThat(result).bodyJson().extractingPath("$.expiresIn").isEqualTo(3600);
        assertThat(result).bodyJson().extractingPath("$.scope").isEqualTo("payments.read");
        assertThat(result).bodyText().doesNotContain(ACCESS_TOKEN);
        // Deneme önbelleği de doldurdu: sonraki istek yeni token almaz.
        send();
        assertThat(tokenRequests.get()).isEqualTo(1);
        // Denetim kaydına yazıldı (sırsız).
        assertThat(jdbc.queryForObject("""
                SELECT details FROM audit_event
                WHERE project_id = ? AND action = 'SEND' AND target_type = 'ENVIRONMENT' ORDER BY id DESC LIMIT 1
                """, String.class, payHub.getId())).isEqualTo("OAuth2 token denemesi başarılı");
    }

    @Test
    void tokenTestOnNonOAuth2CredentialReturns400() {
        put("""
                {"authType": "BEARER", "secret": "some-bearer-token"}
                """);

        assertThat(tokenTest()).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // --- Önbellek süresi (Clock ile zamanı ileri sararak) ---

    @Test
    void cachedTokenIsRefreshedBeforeExpiry() {
        saveOAuth2(null);
        tokenBody = """
                {"access_token": "%s", "expires_in": 120}
                """.formatted(ACCESS_TOKEN);
        Environment environment = environmentRepository.findById(dev.getId()).orElseThrow();
        MutableClock clock = new MutableClock(Instant.parse("2026-12-14T10:00:00Z"));
        OAuth2TokenService service = new OAuth2TokenService(urlGuard, httpClient, jsonMapper, clock);

        AccessToken first = service.getToken(environment, CLIENT_SECRET);
        // 120 sn ömür - 30 sn pay = 90 sn boyunca aynı token kullanılır.
        assertThat(first.refreshAt()).isEqualTo(Instant.parse("2026-12-14T10:01:30Z"));
        clock.advance(Duration.ofSeconds(89));
        service.getToken(environment, CLIENT_SECRET);
        assertThat(tokenRequests.get()).isEqualTo(1);

        clock.advance(Duration.ofSeconds(1));
        service.getToken(environment, CLIENT_SECRET);
        assertThat(tokenRequests.get()).isEqualTo(2);
    }

    @Test
    void accessTokenToStringDoesNotLeak() {
        assertThat(new AccessToken(ACCESS_TOKEN, 60L, null, Instant.now()).toString()).doesNotContain(ACCESS_TOKEN);
    }

    // --- Yardımcılar ---

    private static String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private MvcTestResult saveOAuth2(String scope) {
        return put("""
                {"authType": "OAUTH2_CLIENT_CREDENTIALS", "username": "testhub-client", "secret": "%s",
                 "tokenUrl": "%s/token", "scope": %s}
                """.formatted(CLIENT_SECRET, baseUrl(), scope == null ? "null" : "\"" + scope.replace("\"", "\\\"") + "\""));
    }

    private MvcTestResult put(String json) {
        return mvc.put().uri("/api/projects/{p}/environments/{id}/credential", payHub.getId(), dev.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
    }

    private MvcTestResult tokenTest() {
        return mvc.post().uri("/api/projects/{p}/environments/{id}/credential/token-test", payHub.getId(), dev.getId())
                .exchange();
    }

    private MvcTestResult send() {
        return mvc.post().uri("/api/projects/{p}/explorer/send", payHub.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"environmentId": %d, "method": "GET", "path": "/echo"}
                        """.formatted(dev.getId()))
                .exchange();
    }

    /** Elle ileri sarılabilen saat. Clock soyut bir sınıf; yalnızca üç metodunu doldurmak yetiyor. */
    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }
}
