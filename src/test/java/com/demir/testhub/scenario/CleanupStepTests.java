package com.demir.testhub.scenario;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentRepository;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.jayway.jsonpath.JsonPath;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Faz 4c temizlik adımları uçtan uca. Sahte servis:
 *   POST   /items        201 {"id": "ITEM-n"}
 *   DELETE /items/{id}   204; silinen kimlikler DELETED listesine yazılır (temizlik gerçekten çalıştı mı?)
 *   DELETE /broken/{id}  500 (kalan temizlik adımı)
 *   GET    /fail         500 (kalan ana adım)
 *   GET    /slow         2,5 sn sonra 200 (süre sınırını doldurmak için)
 *
 * Senaryonun süre sınırı 2 sn, temizliğe verilen ek süre 2 sn: ikisinin de dolması birkaç saniyede denenebilsin.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true",
        "testhub.limits.max-run-duration=2s",
        "testhub.limits.cleanup-grace=2s"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CleanupStepTests {

    private static HttpServer server;
    private static final AtomicInteger CREATED = new AtomicInteger();
    // CopyOnWriteArrayList: sahte servis istekleri kendi iş parçacığında karşılıyor; test ana iş parçacığında okuyor.
    private static final List<String> DELETED = new CopyOnWriteArrayList<>();

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final ScenarioRepository scenarioRepository;

    private Project bank;
    private Environment dev;

    @Autowired
    CleanupStepTests(MockMvcTester mvc, ProjectRepository projectRepository,
                     EnvironmentRepository environmentRepository, ScenarioRepository scenarioRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.scenarioRepository = scenarioRepository;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/items", exchange -> {
            if (exchange.getRequestMethod().equals("POST")) {
                respond(exchange, 201, "{\"id\": \"ITEM-" + CREATED.incrementAndGet() + "\"}");
            } else {
                DELETED.add(exchange.getRequestURI().getPath().replace("/items/", ""));
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
            }
        });
        server.createContext("/broken/", exchange -> respond(exchange, 500, "{\"error\": \"boom\"}"));
        server.createContext("/fail", exchange -> respond(exchange, 500, "{\"error\": \"boom\"}"));
        server.createContext("/slow", exchange -> {
            try {
                Thread.sleep(2500);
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
        CREATED.set(0);
        DELETED.clear();
        scenarioRepository.deleteAll();
        projectRepository.deleteAll();
        bank = projectRepository.save(new Project("Bank", null));
        dev = environmentRepository.save(new Environment(bank, "DEV", "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @Test
    void cleanupRunsAfterAPassingScenarioAndIsNotCounted() {
        long scenarioId = createScenario(List.of(step(createTest(), "olustur")), List.of(cleanup(deleteTest(), "sil")));

        MvcTestResult scenario = mvc.get().uri("/api/scenarios/{id}", scenarioId).exchange();
        assertThat(scenario).bodyJson().extractingPath("$.steps[0].phase").isEqualTo("MAIN");
        assertThat(scenario).bodyJson().extractingPath("$.steps[1].phase").isEqualTo("CLEANUP");

        MvcTestResult result = run(scenarioId);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        // "1/1 adım": temizlik sayılmaz.
        assertThat(result).bodyJson().extractingPath("$.passedSteps").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.totalSteps").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.steps[1].position").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.steps[1].phase").isEqualTo("CLEANUP");
        assertThat(result).bodyJson().extractingPath("$.steps[1].status").isEqualTo("PASSED");
        assertThat(result).bodyJson().extractingPath("$.cleanupWarning").isNull();
        assertThat(DELETED).containsExactly("ITEM-1");
    }

    // finally gibi: ana adım kalınca kalan ana adımlar çalışmaz, ama temizlik çalışır ve oluşturulanı siler.
    @Test
    void cleanupRunsEvenWhenAMainStepFails() {
        long scenarioId = createScenario(
                List.of(step(createTest(), "olustur"), step(failTest(), "bozuk"), "{\"type\": \"DELAY\", \"delayMs\": 1}"),
                List.of(cleanup(deleteTest(), "sil")));

        MvcTestResult result = run(scenarioId);

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.passedSteps").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.totalSteps").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.steps[1].status").isEqualTo("FAILED");
        assertThat(result).bodyJson().extractingPath("$.steps[2].status").isEqualTo("SKIPPED");
        assertThat(result).bodyJson().extractingPath("$.steps[3].status").isEqualTo("PASSED");
        assertThat(DELETED).containsExactly("ITEM-1");
    }

    // "Oluştur" hiç çalışmadıysa silinecek bir şey yok: temizlik adımı hata vermez, atlanır.
    @Test
    void aCleanupStepWhoseSourceDidNotRunIsSkipped() {
        long scenarioId = createScenario(List.of(step(failTest(), "bozuk"), step(createTest(), "olustur")),
                List.of(cleanup(deleteTest(), "sil")));

        MvcTestResult result = run(scenarioId);

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.steps[1].status").isEqualTo("SKIPPED");
        assertThat(result).bodyJson().extractingPath("$.steps[2].status").isEqualTo("SKIPPED");
        assertThat(result).bodyJson().extractingPath("$.steps[2].message").asString()
                .startsWith("{{steps.olustur.id}} yok ('olustur' adımı çalışmadı");
        assertThat(result).bodyJson().extractingPath("$.cleanupWarning").isNull();
        assertThat(DELETED).isEmpty();
    }

    // Kalan temizlik adımı senaryoyu kaldırmaz, yalnızca uyarı verir; sonraki temizlik adımı yine çalışır.
    @Test
    void aFailingCleanupOnlyWarnsAndTheRestStillRuns() throws Exception {
        long scenarioId = createScenario(List.of(step(createTest(), "olustur")),
                List.of(cleanup(brokenDeleteTest(), "bozukSil"), cleanup(deleteTest(), "sil")));

        MvcTestResult result = run(scenarioId);

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.steps[1].status").isEqualTo("FAILED");
        assertThat(result).bodyJson().extractingPath("$.steps[2].status").isEqualTo("PASSED");
        assertThat(result).bodyJson().extractingPath("$.cleanupWarning").isEqualTo("Temizlik tamamlanamadı (1 adım "
                + "kaldı); test verisi kalmış olabilir. Senaryonun sonucu bundan etkilenmez.");
        assertThat(DELETED).containsExactly("ITEM-1");

        // Geçmişte de geçti olarak kayıtlı.
        Number runId = JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.runId");
        assertThat(mvc.get().uri("/api/runs/{id}", runId.longValue())).bodyJson()
                .extractingPath("$.summary.passed").isEqualTo(true);
    }

    // Süre sınırı (2 sn) ana adımların ortasında doldu: kalan ana adım çalışmaz, temizlik ek süre içinde çalışır.
    @Test
    void cleanupRunsAfterTheDeadlineWithinTheGracePeriod() {
        long scenarioId = createScenario(
                List.of(step(createTest(), "olustur"), step(slowTest(), "yavas"), "{\"type\": \"DELAY\", \"delayMs\": 1}"),
                List.of(cleanup(deleteTest(), "sil")));

        MvcTestResult result = run(scenarioId);

        assertThat(result).bodyJson().extractingPath("$.stopReason")
                .isEqualTo("Süre sınırı (2 sn) aşıldı; kalan 1 adım çalıştırılmadı.");
        assertThat(result).bodyJson().extractingPath("$.steps[2].status").isEqualTo("SKIPPED");
        assertThat(result).bodyJson().extractingPath("$.steps[3].status").isEqualTo("PASSED");
        assertThat(DELETED).containsExactly("ITEM-1");
    }

    // Ek süre de dolunca kalan temizlik adımları çalışmaz ve uyarı bunu söyler.
    @Test
    void cleanupStopsWhenTheGracePeriodIsOver() {
        long scenarioId = createScenario(List.of(step(createTest(), "olustur"), step(slowTest(), "yavas")),
                List.of(cleanup(slowTest(), "yavasTemizlik"), cleanup(deleteTest(), "sil")));

        MvcTestResult result = run(scenarioId);

        assertThat(result).bodyJson().extractingPath("$.steps[2].status").isEqualTo("PASSED");
        assertThat(result).bodyJson().extractingPath("$.steps[3].status").isEqualTo("SKIPPED");
        assertThat(result).bodyJson().extractingPath("$.steps[3].message")
                .isEqualTo("Süre sınırı ve temizliğe verilen 2 sn ek süre doldu; adım çalıştırılmadı.");
        assertThat(result).bodyJson().extractingPath("$.cleanupWarning").asString()
                .startsWith("Temizlik tamamlanamadı (1 adım süre yetmediği için çalışmadı)");
        assertThat(DELETED).isEmpty();
    }

    // Veri setinde temizlik her satırın sonunda, o satırın oluşturduğunu siler.
    @Test
    void cleanupRunsForEachDatasetRow() {
        long datasetId = create("/api/datasets", """
                {"name": "Kayıtlar-%s", "columns": ["ad"], "rows": [{"ad": "a"}, {"ad": "b"}]}
                """.formatted(UUID.randomUUID()));
        long create = createTest("""
                {"name": "Kayıt oluştur", "method": "POST", "path": "/items", "body": "{\\"ad\\": \\"{{data.ad}}\\"}",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "201"}],
                 "extractions": [{"variable": "id", "source": "JSON_PATH", "expression": "$.id"}]}
                """);
        long scenarioId = create("/api/scenarios", """
                {"name": "Satır başına", "datasetId": %d, "steps": [%s, %s]}
                """.formatted(datasetId, step(create, "olustur"), cleanup(deleteTest(), "sil")));

        MvcTestResult result = run(scenarioId);

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.totalSteps").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.iterations[0].steps[1].phase").isEqualTo("CLEANUP");
        assertThat(result).bodyJson().extractingPath("$.iterations[1].steps[1].status").isEqualTo("PASSED");
        assertThat(result).bodyJson().extractingPath("$.iterations[1].cleanupWarning").isNull();
        assertThat(DELETED).containsExactly("ITEM-1", "ITEM-2");
    }

    @Test
    void cleanupStepsAreValidatedOnSave() {
        long create = createTest();
        long delete = deleteTest();

        // Temizlik en sonda olmalı.
        assertBadRequest(save(cleanup(delete, "sil") + ", " + step(create, "olustur")),
                "2. adım ana bir adım ama temizlik adımlarından sonra geliyor");
        // Yalnızca temizlikten oluşan senaryo bir şey test etmez.
        assertBadRequest(save(cleanup(create, "olustur")),
                "Senaryoda en az bir test (istek) adımı olmalı (temizlik adımları sayılmaz)");
        // Ana adım, kendisinden sonra çalışan temizlik adımının çıktısını kullanamaz.
        long usesCleanup = createTest("""
                {"name": "Temizliğe bakan", "method": "GET", "path": "/items/{id}",
                 "pathParams": {"id": "{{steps.sil.httpStatus}}"}}
                """);
        assertBadRequest(save(step(usesCleanup, "bak") + ", " + cleanup(create, "sil")),
                "'sil' adımı bu adımdan sonra çalışıyor");
    }

    // ---- yardımcılar ----

    private static String step(long testCaseId, String key) {
        return "{\"testCaseId\": " + testCaseId + ", \"key\": \"" + key + "\"}";
    }

    private static String cleanup(long testCaseId, String key) {
        return "{\"testCaseId\": " + testCaseId + ", \"key\": \"" + key + "\", \"phase\": \"CLEANUP\"}";
    }

    /** POST /items: 201 bekler, kimliği "id" olarak çeker. */
    private long createTest() {
        return createTest("""
                {"name": "Kayıt oluştur", "method": "POST", "path": "/items", "body": "{}",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "201"}],
                 "extractions": [{"variable": "id", "source": "JSON_PATH", "expression": "$.id"}]}
                """);
    }

    /** DELETE /items/{id}, id = {{steps.olustur.id}}: 204 bekler. */
    private long deleteTest() {
        return createTest("""
                {"name": "Kaydı sil", "method": "DELETE", "path": "/items/{id}",
                 "pathParams": {"id": "{{steps.olustur.id}}"},
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "204"}]}
                """);
    }

    private long brokenDeleteTest() {
        return createTest("""
                {"name": "Bozuk silme", "method": "DELETE", "path": "/broken/{id}",
                 "pathParams": {"id": "{{steps.olustur.id}}"},
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "204"}]}
                """);
    }

    private long failTest() {
        return createTest("""
                {"name": "Bozuk", "method": "GET", "path": "/fail",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}]}
                """);
    }

    // Aynı projede test adları tekil; bir senaryoda iki yavaş adım olabildiği için adı her seferinde farklı.
    private long slowTest() {
        return createTest("{\"name\": \"Yavaş " + UUID.randomUUID() + "\", \"method\": \"GET\", \"path\": \"/slow\"}");
    }

    private long createTest(String json) {
        return create("/api/projects/" + bank.getId() + "/test-cases", json);
    }

    private long createScenario(List<String> main, List<String> cleanup) {
        String steps = String.join(", ", main) + (cleanup.isEmpty() ? "" : ", " + String.join(", ", cleanup));
        return create("/api/scenarios", "{\"name\": \"Temizlikli-" + UUID.randomUUID() + "\", \"steps\": [" + steps + "]}");
    }

    private long create(String uri, String json) {
        MvcTestResult result = mvc.post().uri(uri).contentType(MediaType.APPLICATION_JSON).content(json).exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }

    private MvcTestResult save(String steps) {
        return mvc.post().uri("/api/scenarios").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Geçersiz\", \"steps\": [" + steps + "]}").exchange();
    }

    private MvcTestResult run(long scenarioId) {
        return mvc.post().uri("/api/scenarios/{id}/run", scenarioId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environments\": {\"" + bank.getId() + "\": " + dev.getId() + "}}")
                .exchange();
    }

    private static void assertBadRequest(MvcTestResult result, String message) {
        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains(message);
    }
}
