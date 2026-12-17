package com.demir.testhub.limits;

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
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sınırların uçtan uca testi. Sınırları bilerek çok küçük ayarlıyoruz ki tetiklemek kolay olsun:
 * projede aynı anda 1 çalıştırma, senaryo/takım süresi 1 ms, istek gövdesi 2 KB.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true",
        "testhub.limits.max-concurrent-runs-per-project=1",
        "testhub.limits.max-run-duration=1ms",
        "testhub.limits.max-request-size=2KB"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LimitsControllerTests {

    private static HttpServer server;
    // /slow isteği geldiğinde "entered" sayılır; test "release"i açana kadar yanıt verilmez.
    private static volatile CountDownLatch entered;
    private static volatile CountDownLatch release;

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;

    private Project project;
    private Environment dev;

    @Autowired
    LimitsControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                          EnvironmentRepository environmentRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        // Birden çok thread: /slow beklerken diğer istekler de yanıtlanabilsin.
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/accounts", exchange -> {
            // Her adım en az 10 ms sürsün ki 1 ms'lik süre sınırı ilk adımdan sonra kesin aşılmış olsun.
            sleep(10);
            respond(exchange, 200, "{\"id\": \"ACC-1\"}");
        });
        server.createContext("/slow", exchange -> {
            entered.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            respond(exchange, 200, "{}");
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @BeforeEach
    void setUp() {
        project = createProject();
        dev = environmentRepository.save(new Environment(project, "DEV", baseUrl()));
    }

    private Project createProject() {
        // Benzersiz ad: diğer test sınıfları da aynı veritabanını kullanabilir.
        return projectRepository.save(new Project("Sınır-" + UUID.randomUUID(), null));
    }

    private static String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void secondRunInTheSameProjectIsRejectedWhileTheFirstIsRunning() throws Exception {
        entered = new CountDownLatch(1);
        release = new CountDownLatch(1);
        long testId = createTest("Hesaplar", "/accounts");
        ExecutorService background = Executors.newSingleThreadExecutor();
        try {
            // 1. çalıştırma arka planda /slow'a istek atar ve orada bekler: projenin tek hakkını tutuyor.
            CompletableFuture<MvcTestResult> first = CompletableFuture.supplyAsync(
                    () -> explorerSend(project, dev, "/slow"), background);
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

            // Aynı projede ikinci çalıştırma: 429.
            MvcTestResult rejected = mvc.post().uri("/api/projects/{p}/test-cases/{id}/run", project.getId(), testId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"environmentId\": " + dev.getId() + "}")
                    .exchange();
            assertThat(rejected).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
            assertThat(rejected).bodyJson().extractingPath("$.detail").asString()
                    .contains("Bu API'de aynı anda en fazla 1");

            // Başka bir projenin hakkı ayrı: o çalışır.
            Project other = createProject();
            Environment otherDev = environmentRepository.save(new Environment(other, "DEV", baseUrl()));
            assertThat(explorerSend(other, otherDev, "/accounts")).hasStatusOk();

            // 1. çalıştırma bitince yer boşalır.
            release.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).hasStatusOk();
            assertThat(explorerSend(project, dev, "/accounts")).hasStatusOk();
        } finally {
            release.countDown();
            background.shutdownNow();
        }
    }

    @Test
    void scenarioSkipsRemainingStepsWhenTimeLimitIsExceeded() {
        long a = createTest("A", "/accounts");
        long b = createTest("B", "/accounts");
        long c = createTest("C", "/accounts");
        long scenarioId = create("scenarios", "{\"name\": \"Uzun-" + UUID.randomUUID() + "\", \"testCaseIds\": [" + a + "," + b + "," + c + "]}");

        MvcTestResult result = run("scenarios", scenarioId);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.steps[0].status").isEqualTo("PASSED");
        assertThat(result).bodyJson().extractingPath("$.steps[1].status").isEqualTo("SKIPPED");
        assertThat(result).bodyJson().extractingPath("$.steps[2].status").isEqualTo("SKIPPED");
        assertThat(result).bodyJson().extractingPath("$.stopReason")
                .isEqualTo("Süre sınırı (1 ms) aşıldı; kalan 2 adım çalıştırılmadı.");
    }

    @Test
    void delayLongerThanTheTimeLeftStopsTheScenarioWithoutWaiting() {
        long a = createTest("A", "/accounts");
        // İlk adım bekleme: ilk adım her zaman başlar, ama 5 sn'lik bekleme 1 ms'lik sınıra sığmaz.
        long scenarioId = create("scenarios", "{\"name\": \"Bekleyen-" + UUID.randomUUID() + "\", \"steps\": ["
                + "{\"type\": \"DELAY\", \"delayMs\": 5000}, {\"testCaseId\": " + a + "}]}");

        long started = System.nanoTime();
        MvcTestResult result = run("scenarios", scenarioId);
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.steps[0].status").isEqualTo("SKIPPED");
        assertThat(result).bodyJson().extractingPath("$.steps[1].status").isEqualTo("SKIPPED");
        assertThat(result).bodyJson().extractingPath("$.stopReason")
                .isEqualTo("Süre sınırı (1 ms) 5 sn beklemeye yetmiyor; kalan 2 adım çalıştırılmadı.");
        // Hiç beklemedi: sınıra kadar uyumak sonucu değiştirmez, yalnızca iş parçacığını boşa tutar.
        assertThat(elapsedMs).isLessThan(4000);
    }

    @Test
    void suiteStopsWhenTimeLimitIsExceeded() {
        long a = createTest("A", "/accounts");
        long b = createTest("B", "/accounts");
        long c = createTest("C", "/accounts");
        long suiteId = create("test-suites", "{\"name\": \"Uzun-" + UUID.randomUUID() + "\", \"testCaseIds\": [" + a + "," + b + "," + c + "]}");

        MvcTestResult result = run("test-suites", suiteId);

        assertThat(result).hasStatusOk();
        // Çalışmayan testler "geçti" sayılmaz: 1/3, KALDI.
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.passedTests").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.totalTests").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.results.length()").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.stopReason").asString().contains("kalan 2 test");
    }

    @Test
    void tooLargeRequestBodyIsRejectedBeforeReadingIt() {
        String bigDescription = "x".repeat(3000);
        MvcTestResult result = mvc.post().uri("/api/projects")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Büyük\", \"description\": \"" + bigDescription + "\"}")
                .exchange();

        assertThat(result).hasStatus(HttpStatus.CONTENT_TOO_LARGE);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("en fazla 2 KB");
    }

    @Test
    void bodyWithoutContentLengthIsRejected() {
        MvcTestResult result = mvc.post().uri("/api/projects")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Transfer-Encoding", "chunked")
                .exchange();

        assertThat(result).hasStatus(HttpStatus.LENGTH_REQUIRED);
    }

    private MvcTestResult explorerSend(Project target, Environment environment, String path) {
        return mvc.post().uri("/api/projects/{p}/explorer/send", target.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environmentId\": " + environment.getId() + ", \"method\": \"GET\", \"path\": \"" + path + "\"}")
                .exchange();
    }

    private long createTest(String name, String path) {
        return create("projects/" + project.getId() + "/test-cases", """
                {"name": "%s", "method": "GET", "path": "%s",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}]}
                """.formatted(name, path));
    }

    // Senaryo ve takımlar projeden bağımsız (V14); adları tüm sistemde benzersiz olmalı.
    private long create(String collection, String json) {
        MvcTestResult result = mvc.post().uri("/api/" + collection)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }

    private MvcTestResult run(String collection, long id) {
        return mvc.post().uri("/api/" + collection + "/{id}/run", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environments\": {\"" + project.getId() + "\": " + dev.getId() + "}}")
                .exchange();
    }
}
