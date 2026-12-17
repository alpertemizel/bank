package com.demir.testhub.testrun;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentRepository;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.demir.testhub.scenario.ScenarioRepository;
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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Faz 4a: tekrar deneme (retry) ve BELİRSİZ sonuç. Hedef 127.0.0.1'de, bilerek hata veren küçük bir sahte servis.
 *
 * Süreler kısaltıldı ki testler hızlı bitsin: zaman aşımı 500 ms, ilk bekleme 20 ms (sonra 40 ms, 80 ms),
 * Retry-After için üst sınır 2 sn.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true",
        "testhub.outbound.response-timeout=500ms",
        "testhub.outbound.retry-base-delay=20ms",
        "testhub.outbound.max-retry-after=2s"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RetryTests {

    private static HttpServer server;
    // Her yola kaç istek geldi: tekrar denemenin gerçekten (ya da hiç) yapıldığını sunucu tarafından da görmek için.
    private static final Map<String, AtomicInteger> CALLS = new ConcurrentHashMap<>();

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final ScenarioRepository scenarioRepository;

    private Project bank;
    private Environment dev;

    @Autowired
    RetryTests(MockMvcTester mvc, ProjectRepository projectRepository, EnvironmentRepository environmentRepository,
               ScenarioRepository scenarioRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.scenarioRepository = scenarioRepository;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        // Yavaş yanıt veren istek diğerlerini bekletmesin: her isteğe ayrı iş parçacığı.
        server.setExecutor(Executors.newCachedThreadPool());
        // İlk iki istek 503 (geçici), sonra 200.
        server.createContext("/flaky", exchange -> {
            int call = count(exchange);
            respond(exchange, call <= 2 ? 503 : 200, "{\"call\": " + call + "}", null);
        });
        // İlk istek 429 "hemen tekrar dene" (Retry-After: 0), sonra 200.
        server.createContext("/busy", exchange -> {
            int call = count(exchange);
            respond(exchange, call == 1 ? 429 : 200, "{}", call == 1 ? "0" : null);
        });
        // Her zaman 503 "2 dakika sonra gel": beklemeye değmez.
        server.createContext("/later", exchange -> {
            count(exchange);
            respond(exchange, 503, "{}", "120");
        });
        // Her zaman 500: geçici bir hata değil, tekrar denenmez.
        server.createContext("/broken", exchange -> {
            count(exchange);
            respond(exchange, 500, "{}", null);
        });
        // Zaman aşımından (500 ms) uzun sürer.
        server.createContext("/slow", exchange -> {
            count(exchange);
            try {
                Thread.sleep(1500);
                respond(exchange, 200, "{}", null);
            } catch (InterruptedException | IOException e) {
                // İstemci beklemeyi bırakıp bağlantıyı kesti; beklenen durum.
            }
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    private static int count(HttpExchange exchange) {
        return CALLS.computeIfAbsent(exchange.getRequestURI().getPath(), p -> new AtomicInteger()).incrementAndGet();
    }

    private static int calls(String path) {
        AtomicInteger counter = CALLS.get(path);
        return counter == null ? 0 : counter.get();
    }

    private static void respond(HttpExchange exchange, int status, String body, String retryAfter) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        if (retryAfter != null) {
            exchange.getResponseHeaders().add("Retry-After", retryAfter);
        }
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @BeforeEach
    void setUp() {
        CALLS.clear();
        scenarioRepository.deleteAll();
        projectRepository.deleteAll();
        bank = projectRepository.save(new Project("Bank", null));
        dev = environmentRepository.save(new Environment(bank, "DEV", "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @Test
    void transientErrorsAreRetriedWithGrowingWaitsUntilTheRequestSucceeds() {
        long test = createTest("GET", "/flaky", 3);

        MvcTestResult result = run(test, dev);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.attempts.length()").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.attempts[0].status").isEqualTo(503);
        assertThat(result).bodyJson().extractingPath("$.attempts[0].waitedMs").isNull();
        assertThat(result).bodyJson().extractingPath("$.attempts[1].status").isEqualTo(503);
        assertThat(result).bodyJson().extractingPath("$.attempts[1].waitedMs").isEqualTo(20);
        assertThat(result).bodyJson().extractingPath("$.attempts[2].status").isEqualTo(200);
        assertThat(result).bodyJson().extractingPath("$.attempts[2].waitedMs").isEqualTo(40);
        // Ekrandaki yanıt son denemenin yanıtı.
        assertThat(result).bodyJson().extractingPath("$.exchange.status").isEqualTo(200);
        assertThat(calls("/flaky")).isEqualTo(3);
    }

    @Test
    void retryingStopsAfterTheConfiguredNumberOfRetries() {
        long test = createTest("GET", "/flaky", 1);

        MvcTestResult result = run(test, dev);

        // 1 tekrar = toplam 2 gönderim; ikisi de 503, durum doğrulaması kalır.
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.ambiguous").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.attempts.length()").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.exchange.status").isEqualTo(503);
        assertThat(calls("/flaky")).isEqualTo(2);
    }

    @Test
    void retryAfterIsHonouredButNotWhenItAsksForTooLongAWait() {
        MvcTestResult busy = run(createTest("GET", "/busy", 2), dev);

        assertThat(busy).bodyJson().extractingPath("$.passed").isEqualTo(true);
        // Sunucu "0 sn" dedi: kendi beklememiz (20 ms) yerine onunki.
        assertThat(busy).bodyJson().extractingPath("$.attempts[1].waitedMs").isEqualTo(0);

        MvcTestResult later = run(createTest("GET", "/later", 3), dev);

        assertThat(later).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(later).bodyJson().extractingPath("$.attempts.length()").isEqualTo(1);
        assertThat(later).bodyJson().extractingPath("$.attempts[0].note").asString()
                .isEqualTo("Sunucu 120 sn sonra tekrar denenmesini istedi (Retry-After); en fazla 2 sn beklenir, "
                        + "tekrar denenmedi.");
        assertThat(calls("/later")).isEqualTo(1);
    }

    @Test
    void permanentErrorsAreNotRetried() {
        MvcTestResult result = run(createTest("GET", "/broken", 3), dev);

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.attempts").isNull();
        assertThat(calls("/broken")).isEqualTo(1);
    }

    @Test
    void aTimedOutGetIsRetriedAndFailsButIsNotAmbiguous() {
        MvcTestResult result = run(createTest("GET", "/slow", 1), dev);

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        // GET veriyi değiştirmez: yanıt gelmese de belirsiz bir işlem yok.
        assertThat(result).bodyJson().extractingPath("$.ambiguous").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.error").asString()
                .startsWith("Hedef sistem 500 ms içinde yanıt vermedi")
                .endsWith("(2 deneme)");
        assertThat(result).bodyJson().extractingPath("$.attempts[0].error").asString().contains("500 ms");
        assertThat(calls("/slow")).isEqualTo(2);
    }

    // Banka kuralı: ödeme POST'u yanıtsız kaldıysa işlem yapılmış olabilir. Tekrar gönderilmez, sonuç BELİRSİZ.
    @Test
    void aTimedOutPostIsAmbiguousAndIsNotRetried() {
        MvcTestResult result = run(createTest("POST", "/slow", null), dev);

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.ambiguous").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.error").asString()
                .startsWith("Sonuç belirsiz: istek gönderildi ama yanıt alınamadı. Hedef sistem 500 ms içinde")
                .contains("Kaydın oluşup oluşmadığını ayrıca kontrol edin.");
        assertThat(result).bodyJson().extractingPath("$.attempts").isNull();
        assertThat(calls("/slow")).isEqualTo(1);
    }

    // Bağlantı hiç kurulamadıysa istek sunucuya ulaşmamıştır: POST de olsa belirsizlik yok, düz başarısız.
    @Test
    void aRefusedConnectionIsNotAmbiguousEvenForAPost() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        }
        Environment down = environmentRepository.save(new Environment(bank, "DOWN", "http://127.0.0.1:" + closedPort));

        MvcTestResult result = run(createTest("POST", "/payments", null), down);

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.ambiguous").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.error").asString().startsWith("Hedef sisteme bağlanılamadı");
    }

    @Test
    void retryIsOnlyAllowedForSafeMethodsAndUpToThreeTimes() {
        assertThat(save(testJson("POST", "/payments", 1))).hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.detail").asString()
                .isEqualTo("Tekrar deneme yalnızca GET, HEAD ve OPTIONS isteklerinde açılabilir. POST isteği yeniden "
                        + "gönderilirse işlem iki kez yapılabilir (ör. çift ödeme).");
        assertThat(save(testJson("GET", "/flaky", 4))).hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.detail").asString().contains("0 ile 3 arasında");

        long test = createTest("GET", "/flaky", 2);
        assertThat(mvc.get().uri("/api/projects/{p}/test-cases/{id}", bank.getId(), test).exchange())
                .bodyJson().extractingPath("$.retryAttempts").isEqualTo(2);
        // GET'i POST'a çevirip tekrar denemeyi açık bırakmak da reddedilir.
        MvcTestResult update = mvc.put().uri("/api/projects/{p}/test-cases/{id}", bank.getId(), test)
                .contentType(MediaType.APPLICATION_JSON)
                .content(testJson("POST", "/flaky", 2))
                .exchange();
        assertThat(update).hasStatus(HttpStatus.BAD_REQUEST);
        // Alan gönderilmezse 0 (eski istemciler ve mevcut testler etkilenmez).
        long plain = createTest("POST", "/payments", null);
        assertThat(mvc.get().uri("/api/projects/{p}/test-cases/{id}", bank.getId(), plain).exchange())
                .bodyJson().extractingPath("$.retryAttempts").isEqualTo(0);
    }

    // Senaryoda belirsiz adım: sonraki adımlar bilinmeyen bir duruma dayanırdı, çalıştırılmaz.
    @Test
    void anAmbiguousStepStopsTheScenario() {
        long pay = createTest("POST", "/slow", null);
        long check = createTest("GET", "/flaky", 3);
        MvcTestResult saved = mvc.post().uri("/api/scenarios")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Ödeme", "steps": [{"testCaseId": %d, "key": "pay"}, {"testCaseId": %d, "key": "check"}]}
                        """.formatted(pay, check))
                .exchange();
        assertThat(saved).hasStatus(HttpStatus.CREATED);
        long scenarioId = idFrom(saved);

        MvcTestResult result = mvc.post().uri("/api/scenarios/{id}/run", scenarioId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environments\": {\"" + bank.getId() + "\": " + dev.getId() + "}}")
                .exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.steps[0].status").isEqualTo("AMBIGUOUS");
        assertThat(result).bodyJson().extractingPath("$.steps[0].message").asString().startsWith("Sonuç belirsiz");
        assertThat(result).bodyJson().extractingPath("$.steps[0].result.ambiguous").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.steps[1].status").isEqualTo("SKIPPED");
        assertThat(calls("/flaky")).isZero();
    }

    private static String testJson(String method, String path, Integer retryAttempts) {
        return """
                {"name": "%s %s", "method": "%s", "path": "%s", %s
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}]}
                """.formatted(method, path, method, path,
                (method.equals("GET") ? "" : "\"body\": \"{}\", ")
                        + (retryAttempts == null ? "" : "\"retryAttempts\": " + retryAttempts + ","));
    }

    private MvcTestResult save(String json) {
        return mvc.post().uri("/api/projects/{p}/test-cases", bank.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
    }

    private long createTest(String method, String path, Integer retryAttempts) {
        MvcTestResult result = save(testJson(method, path, retryAttempts));
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private MvcTestResult run(long testCaseId, Environment environment) {
        return mvc.post().uri("/api/projects/{p}/test-cases/{id}/run", bank.getId(), testCaseId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environmentId\": " + environment.getId() + "}")
                .exchange();
    }

    private static long idFrom(MvcTestResult result) {
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }
}
