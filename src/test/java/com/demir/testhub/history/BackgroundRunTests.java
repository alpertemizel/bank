package com.demir.testhub.history;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentRepository;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.demir.testhub.scenario.ScenarioRepository;
import com.demir.testhub.suite.TestSuiteRepository;
import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Arka planda çalıştırma ve iptal (Faz 6a) uçtan uca: ?async=true → 202 → GET /api/runs/{id} ile izle → iptal et.
 *
 * Hedef 127.0.0.1'de küçük bir sahte servis. "/gate" isteği, test "geç" diyene kadar (gate latch'i açılana kadar)
 * yanıt vermez: böylece çalıştırmayı tam istediğimiz anda "sürüyor" halde yakalayabiliyoruz.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BackgroundRunTests {

    private static final Duration WAIT = Duration.ofSeconds(15);

    private static HttpServer server;
    // Her testte yenilenir. volatile: sahte servisin thread'i testin yazdığı yeni nesneyi görsün.
    private static volatile CountDownLatch gate;
    private static volatile CountDownLatch gateEntered;
    private static final AtomicInteger cleanupCalls = new AtomicInteger();

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final RunRecordRepository runRecordRepository;
    private final ScenarioRepository scenarioRepository;
    private final TestSuiteRepository testSuiteRepository;
    private final RunLauncher runLauncher;

    private Project payHub;
    private Environment dev;

    @Autowired
    BackgroundRunTests(MockMvcTester mvc, ProjectRepository projectRepository,
                       EnvironmentRepository environmentRepository, RunRecordRepository runRecordRepository,
                       ScenarioRepository scenarioRepository, TestSuiteRepository testSuiteRepository,
                       RunLauncher runLauncher) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.runRecordRepository = runRecordRepository;
        this.scenarioRepository = scenarioRepository;
        this.testSuiteRepository = testSuiteRepository;
        this.runLauncher = runLauncher;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/fast", exchange -> respond(exchange, 200, "{\"ok\": true}"));
        server.createContext("/gate", exchange -> {
            gateEntered.countDown();
            try {
                gate.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            respond(exchange, 200, "{\"ok\": true}");
        });
        server.createContext("/cleanup", exchange -> {
            cleanupCalls.incrementAndGet();
            respond(exchange, 200, "{\"deleted\": true}");
        });
        // Varsayılan tek thread: "/gate" beklerken diğer istekler de beklerdi.
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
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
        gate = new CountDownLatch(1);
        gateEntered = new CountDownLatch(1);
        cleanupCalls.set(0);
        scenarioRepository.deleteAll();
        testSuiteRepository.deleteAll();
        runRecordRepository.deleteAll();
        projectRepository.deleteAll();
        payHub = projectRepository.save(new Project("PayHub", null));
        dev = environmentRepository.save(new Environment(payHub, "DEV",
                "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    // Bir test yarıda kalırsa bekleyen sahte istek de serbest kalsın.
    @AfterEach
    void releaseGate() {
        gate.countDown();
    }

    @Test
    void asyncScenarioReturns202AndFinishesInTheBackground() {
        long first = createTest("Hesaplar", "/fast");
        long second = createTest("Hesap", "/fast");
        long scenarioId = createScenario("Akış", step(first, "hesaplar"), step(second, "hesap"));

        MvcTestResult started = runAsync("/api/scenarios/{id}/run", scenarioId);

        assertThat(started).hasStatus(HttpStatus.ACCEPTED);
        assertThat(started).bodyJson().extractingPath("$.status").isEqualTo("RUNNING");
        long runId = runIdFrom(started);
        assertThat(started.getResponse().getHeader("Location")).isEqualTo("/api/runs/" + runId);

        String detail = awaitStatus(runId, "COMPLETED");
        assertThat((Boolean) JsonPath.read(detail, "$.summary.passed")).isTrue();
        assertThat((Integer) JsonPath.read(detail, "$.summary.passedCount")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(detail, "$.summary.totalCount")).isEqualTo(2);
        assertThat((Object) JsonPath.read(detail, "$.summary.progress")).isNull();
        assertThat((String) JsonPath.read(detail, "$.result.scenarioName")).isEqualTo("Akış");
        assertThat((String) JsonPath.read(detail, "$.result.steps[1].status")).isEqualTo("PASSED");
    }

    @Test
    void runningScenarioShowsProgressAndCancelStopsItAfterTheCurrentRequest() throws InterruptedException {
        long fast = createTest("Hızlı", "/fast");
        long slow = createTest("Yavaş", "/gate");
        long cleanup = createTest("Temizle", "/cleanup");
        long scenarioId = createScenario("İptal edilecek", step(fast, "ilk"), step(slow, "yavas"), step(fast, "son"),
                "{\"testCaseId\": " + cleanup + ", \"key\": \"temizle\", \"phase\": \"CLEANUP\"}");

        long runId = runIdFrom(runAsync("/api/scenarios/{id}/run", scenarioId));
        // Çalıştırma 2. adımın isteğinde bekliyor.
        assertThat(gateEntered.await(WAIT.toSeconds(), TimeUnit.SECONDS)).isTrue();

        MvcTestResult running = mvc.get().uri("/api/runs/{id}", runId).exchange();
        assertThat(running).bodyJson().extractingPath("$.summary.status").isEqualTo("RUNNING");
        assertThat(running).bodyJson().extractingPath("$.result").isNull();
        assertThat(running).bodyJson().extractingPath("$.summary.progress.done").isEqualTo(1);
        assertThat(running).bodyJson().extractingPath("$.summary.progress.total").isEqualTo(3);
        assertThat(running).bodyJson().extractingPath("$.summary.progress.unit").isEqualTo("adım");
        assertThat(running).bodyJson().extractingPath("$.summary.progress.cancelRequested").isEqualTo(false);
        // "Şu an süren" filtresi.
        MvcTestResult active = mvc.get().uri("/api/runs?status=RUNNING").exchange();
        assertThat(active).bodyJson().extractingPath("$.totalElements").isEqualTo(1);

        MvcTestResult cancel = mvc.post().uri("/api/runs/{id}/cancel", runId).exchange();
        assertThat(cancel).hasStatus(HttpStatus.ACCEPTED);
        // Sürmekte olan istek yarıda kesilmez: durum hâlâ RUNNING, iptal istendi.
        assertThat(cancel).bodyJson().extractingPath("$.status").isEqualTo("RUNNING");
        assertThat(cancel).bodyJson().extractingPath("$.progress.cancelRequested").isEqualTo(true);
        // İkinci istek de kabul edilir (aynı yanıt); denetim kaydı yine bir kez yazılır.
        assertThat(mvc.post().uri("/api/runs/{id}/cancel", runId).exchange()).hasStatus(HttpStatus.ACCEPTED);

        gate.countDown();
        String detail = awaitStatus(runId, "CANCELLED");

        assertThat((Boolean) JsonPath.read(detail, "$.summary.passed")).isFalse();
        // Sürmekte olan istek tamamlandı, sıradaki adım çalıştırılmadı.
        assertThat((String) JsonPath.read(detail, "$.result.steps[1].status")).isEqualTo("PASSED");
        assertThat((String) JsonPath.read(detail, "$.result.steps[2].status")).isEqualTo("SKIPPED");
        assertThat((String) JsonPath.read(detail, "$.result.stopReason"))
                .isEqualTo("Çalıştırma iptal edildi; kalan 1 adım çalıştırılmadı.");
        // Temizlik yine çalıştı (Java'daki finally gibi).
        assertThat((String) JsonPath.read(detail, "$.result.steps[3].status")).isEqualTo("PASSED");
        assertThat(cleanupCalls.get()).isEqualTo(1);

        MvcTestResult audit = mvc.get().uri("/api/audit-events?projectId={p}", payHub.getId()).exchange();
        List<String> actions = JsonPath.read(body(audit),
                "$.items[*].action");
        assertThat(actions).filteredOn("CANCEL"::equals).hasSize(1);

        // Bitmiş çalıştırma bir daha iptal edilemez.
        MvcTestResult again = mvc.post().uri("/api/runs/{id}/cancel", runId).exchange();
        assertThat(again).hasStatus(HttpStatus.CONFLICT);
        assertThat(again).bodyJson().extractingPath("$.detail").asString().contains("zaten bitmiş");
    }

    @Test
    void cancelWakesUpALongDelayStep() {
        long fast = createTest("Hızlı", "/fast");
        long scenarioId = createScenario("Bekleyen", step(fast, "ilk"), "{\"type\": \"DELAY\", \"delayMs\": 60000}",
                step(fast, "son"));

        long runId = runIdFrom(runAsync("/api/scenarios/{id}/run", scenarioId));
        awaitProgress(runId, 1);
        assertThat(mvc.post().uri("/api/runs/{id}/cancel", runId).exchange()).hasStatus(HttpStatus.ACCEPTED);

        String detail = awaitStatus(runId, "CANCELLED");
        // 60 sn beklenmedi: iptal beklemeyi hemen bitirdi.
        assertThat(((Number) JsonPath.read(detail, "$.summary.durationMs")).longValue()).isLessThan(10_000);
        assertThat((String) JsonPath.read(detail, "$.result.steps[1].status")).isEqualTo("SKIPPED");
        assertThat((String) JsonPath.read(detail, "$.result.steps[1].message")).startsWith("Çalıştırma iptal edildi");
        assertThat((String) JsonPath.read(detail, "$.result.steps[2].status")).isEqualTo("SKIPPED");
    }

    @Test
    void suitesAndSingleTestsCanRunInTheBackgroundToo() {
        long fast = createTest("Hızlı", "/fast");
        long suiteId = createSuite("Regresyon", fast, createTest("Hızlı 2", "/fast"));

        long suiteRun = runIdFrom(runAsync("/api/test-suites/{id}/run", suiteId));
        String suite = awaitStatus(suiteRun, "COMPLETED");
        assertThat((String) JsonPath.read(suite, "$.summary.kind")).isEqualTo("SUITE");
        assertThat((Integer) JsonPath.read(suite, "$.result.passedTests")).isEqualTo(2);

        MvcTestResult started = mvc.post().uri("/api/projects/{p}/test-cases/{id}/run?async=true", payHub.getId(), fast)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environmentId\": " + dev.getId() + "}")
                .exchange();
        assertThat(started).hasStatus(HttpStatus.ACCEPTED);
        String test = awaitStatus(runIdFrom(started), "COMPLETED");
        assertThat((String) JsonPath.read(test, "$.summary.kind")).isEqualTo("TEST");
        assertThat((Boolean) JsonPath.read(test, "$.result.passed")).isTrue();
    }

    @Test
    void validationErrorsAreReturnedBeforeTheRunStarts() {
        long fast = createTest("Hızlı", "/fast");
        long scenarioId = createScenario("Akış", step(fast, "ilk"));

        assertThat(runAsync("/api/scenarios/{id}/run", 999_999)).hasStatus(HttpStatus.NOT_FOUND);
        // Ortam seçilmemiş: 400, kayıt yazılmaz.
        MvcTestResult noEnvironment = mvc.post().uri("/api/scenarios/{id}/run?async=true", scenarioId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environments\": {}}")
                .exchange();
        assertThat(noEnvironment).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(runRecordRepository.count()).isZero();
        assertThat(mvc.post().uri("/api/runs/{id}/cancel", 999_999).exchange()).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void synchronousRunsAreRecordedAsCompleted() {
        long fast = createTest("Hızlı", "/fast");
        long scenarioId = createScenario("Akış", step(fast, "ilk"));

        MvcTestResult result = mvc.post().uri("/api/scenarios/{id}/run", scenarioId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(environments())
                .exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        MvcTestResult list = mvc.get().uri("/api/runs?projectId={p}", payHub.getId()).exchange();
        assertThat(list).bodyJson().extractingPath("$.items[0].status").isEqualTo("COMPLETED");
    }

    @Test
    void leftoverRunningRecordsAreMarkedInterruptedAndLeftOutOfTheDashboard() {
        // Önceki çalışmadan kalmış gibi: veritabanında RUNNING ama bu sunucuda böyle bir çalıştırma yok.
        long runId = runRecordRepository.nextId();
        runRecordRepository.save(RunRecord.running(NewRun.singleProject(runId, payHub.getId(), RunKind.TEST, 1L,
                "Yarım kalan", dev.getId(), "DEV", Instant.now(), 1, RunTrigger.MANUAL, null)));

        MvcTestResult notHere = mvc.post().uri("/api/runs/{id}/cancel", runId).exchange();
        assertThat(notHere).hasStatus(HttpStatus.CONFLICT);
        assertThat(notHere).bodyJson().extractingPath("$.detail").asString().contains("bu sunucuda çalışmıyor");
        MvcTestResult dashboard = mvc.get().uri("/api/dashboard?projectId={p}", payHub.getId()).exchange();
        assertThat(dashboard).bodyJson().extractingPath("$.summary.totalRuns").isEqualTo(0);

        // Uygulama açılırken yapılan işaretleme.
        runLauncher.interruptLeftovers();

        MvcTestResult detail = mvc.get().uri("/api/runs/{id}", runId).exchange();
        assertThat(detail).bodyJson().extractingPath("$.summary.status").isEqualTo("INTERRUPTED");
        assertThat(detail).bodyJson().extractingPath("$.result").isNull();
        assertThat(mvc.post().uri("/api/runs/{id}/cancel", runId).exchange()).hasStatus(HttpStatus.CONFLICT);
    }

    // --- yardımcılar ---

    /** Çalıştırma bu duruma geçene kadar bekler (en fazla WAIT) ve ayrıntısını (JSON metni) döner. */
    private String awaitStatus(long runId, String status) {
        return await(runId, json -> status.equals(JsonPath.read(json, "$.summary.status")),
                "durum " + status);
    }

    /** Süren çalıştırmada en az "done" iş bitene kadar bekler. */
    private void awaitProgress(long runId, int done) {
        await(runId, json -> {
            Integer current = JsonPath.read(json, "$.summary.progress.done");
            return current != null && current >= done;
        }, "ilerleme " + done);
    }

    private String await(long runId, java.util.function.Predicate<String> condition, String what) {
        Instant giveUp = Instant.now().plus(WAIT);
        String last = null;
        while (Instant.now().isBefore(giveUp)) {
            MvcTestResult result = mvc.get().uri("/api/runs/{id}", runId).exchange();
            last = body(result);
            try {
                if (condition.test(last)) {
                    return last;
                }
            } catch (RuntimeException ignored) {
                // Alan henüz yok (ör. ilerleme bitince null olur); bir sonraki turda tekrar bakılır.
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new AssertionError("Çalıştırma #" + runId + " beklenen hale gelmedi (" + what + "). Son: " + last);
    }

    private long createTest(String name, String path) {
        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-cases", payHub.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "%s", "method": "GET", "path": "%s",
                         "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}]}
                        """.formatted(name, path))
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private static String step(long testCaseId, String key) {
        return "{\"testCaseId\": " + testCaseId + ", \"key\": \"" + key + "\"}";
    }

    private long createScenario(String name, String... steps) {
        MvcTestResult result = mvc.post().uri("/api/scenarios")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"" + name + "\", \"steps\": [" + String.join(", ", steps) + "]}")
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private long createSuite(String name, long... testCaseIds) {
        StringBuilder ids = new StringBuilder();
        for (long id : testCaseIds) {
            ids.append(ids.isEmpty() ? "" : ",").append(id);
        }
        MvcTestResult result = mvc.post().uri("/api/test-suites")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"" + name + "\", \"testCaseIds\": [" + ids + "]}")
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private MvcTestResult runAsync(String uri, long id) {
        return mvc.post().uri(uri + "?async=true", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(environments())
                .exchange();
    }

    private String environments() {
        return "{\"environments\": {\"" + payHub.getId() + "\": " + dev.getId() + "}}";
    }

    private static long runIdFrom(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.ACCEPTED);
        return ((Number) JsonPath.read(body(result), "$.runId"))
                .longValue();
    }

    // getContentAsString kontrollü bir hata (UnsupportedEncodingException) bildirir; baytlardan kendimiz çeviriyoruz.
    private static String body(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    private static long idFrom(MvcTestResult result) {
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }
}
