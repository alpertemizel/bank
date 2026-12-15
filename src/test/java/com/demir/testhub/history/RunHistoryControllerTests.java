package com.demir.testhub.history;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentRepository;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.demir.testhub.scenario.ScenarioRepository;
import com.demir.testhub.suite.TestSuiteRepository;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Çalıştırma geçmişi uçtan uca: test/senaryo/takım çalıştır → geçmişte gör → ayrıntısını aç.
 * Hedef olarak 127.0.0.1'de küçük bir sahte servis (diğer çalıştırma testleriyle aynı yöntem).
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RunHistoryControllerTests {

    private static HttpServer server;

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final RunRecordRepository runRecordRepository;
    private final ScenarioRepository scenarioRepository;
    private final TestSuiteRepository testSuiteRepository;

    private Project payHub;
    private Environment dev;

    @Autowired
    RunHistoryControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                              EnvironmentRepository environmentRepository, RunRecordRepository runRecordRepository,
                              ScenarioRepository scenarioRepository, TestSuiteRepository testSuiteRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.runRecordRepository = runRecordRepository;
        this.scenarioRepository = scenarioRepository;
        this.testSuiteRepository = testSuiteRepository;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/accounts", exchange -> respond(exchange, 200, "{\"id\": \"ACC-1\"}"));
        server.createContext("/broken", exchange -> respond(exchange, 500, "{\"error\": \"boom\"}"));
        // Sentetik test kartı (Luhn'dan geçer) ve CVV dönen bir servis.
        server.createContext("/cards", exchange -> respond(exchange, 200,
                "{\"pan\": \"4111 1111 1111 1111\", \"cvv\": \"123\", \"orderNo\": \"4111111111111112\"}"));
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
        // Senaryo, takım ve çok projeli çalıştırma kayıtları projeyle birlikte silinmez (V14).
        scenarioRepository.deleteAll();
        testSuiteRepository.deleteAll();
        runRecordRepository.deleteAll();
        projectRepository.deleteAll();
        payHub = projectRepository.save(new Project("PayHub", null));
        dev = environmentRepository.save(new Environment(payHub, "DEV", "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @Test
    void everyKindOfRunIsRecordedNewestFirst() {
        long ok = createTest("Hesaplar", "/accounts");
        long broken = createTest("Bozuk", "/broken");
        runTest(ok);
        long scenarioId = create("scenarios", "Akış", ok, broken);
        assertThat(runAll("/api/scenarios/{id}/run", scenarioId)).hasStatusOk();
        long suiteId = create("test-suites", "Regresyon", ok, broken);
        assertThat(runAll("/api/test-suites/{id}/run", suiteId)).hasStatusOk();

        MvcTestResult list = mvc.get().uri("/api/runs?projectId={p}", payHub.getId()).exchange();

        assertThat(list).hasStatusOk();
        assertThat(list).bodyJson().extractingPath("$.totalElements").isEqualTo(3);
        // En yeni önce: takım, senaryo, test.
        assertThat(list).bodyJson().extractingPath("$.items[0].kind").isEqualTo("SUITE");
        assertThat(list).bodyJson().extractingPath("$.items[0].targetName").isEqualTo("Regresyon");
        assertThat(list).bodyJson().extractingPath("$.items[0].passed").isEqualTo(false);
        assertThat(list).bodyJson().extractingPath("$.items[0].passedCount").isEqualTo(1);
        assertThat(list).bodyJson().extractingPath("$.items[0].totalCount").isEqualTo(2);
        assertThat(list).bodyJson().extractingPath("$.items[0].environmentName").isEqualTo("DEV");
        assertThat(list).bodyJson().extractingPath("$.items[1].kind").isEqualTo("SCENARIO");
        assertThat(list).bodyJson().extractingPath("$.items[2].kind").isEqualTo("TEST");
        assertThat(list).bodyJson().extractingPath("$.items[2].passed").isEqualTo(true);
        assertThat(list).bodyJson().extractingPath("$.items[2].targetId").isEqualTo((int) ok);
        assertThat(list).bodyJson().extractingPath("$.items[0].projectIds[0]").isEqualTo(payHub.getId().intValue());

        // Ayrıntı: sonuç, çalıştırma anında dönen JSON'la aynı yapıda (JSON nesnesi, metin değil).
        long suiteRunId = runRecordRepository.findAll().stream()
                .filter(r -> r.getKind() == RunKind.SUITE).findFirst().orElseThrow().getId();
        MvcTestResult detail = mvc.get().uri("/api/runs/{id}", suiteRunId).exchange();
        assertThat(detail).hasStatusOk();
        assertThat(detail).bodyJson().extractingPath("$.summary.kind").isEqualTo("SUITE");
        assertThat(detail).bodyJson().extractingPath("$.result.suiteName").isEqualTo("Regresyon");
        assertThat(detail).bodyJson().extractingPath("$.result.results[1].exchange.status").isEqualTo(500);
    }

    @Test
    void listCanBeFilteredAndPaged() {
        long a = createTest("A", "/accounts");
        long b = createTest("B", "/accounts");
        runTest(a);
        runTest(a);
        runTest(a);
        runTest(b);

        MvcTestResult onlyA = mvc.get().uri("/api/runs?kind=TEST&targetId={t}&size=2", a)
                .exchange();
        assertThat(onlyA).bodyJson().extractingPath("$.totalElements").isEqualTo(3);
        assertThat(onlyA).bodyJson().extractingPath("$.totalPages").isEqualTo(2);
        assertThat(onlyA).bodyJson().extractingPath("$.items.length()").isEqualTo(2);

        MvcTestResult secondPage = mvc.get()
                .uri("/api/runs?kind=TEST&targetId={t}&size=2&page=1", a).exchange();
        assertThat(secondPage).bodyJson().extractingPath("$.items.length()").isEqualTo(1);

        MvcTestResult suites = mvc.get().uri("/api/runs?kind=SUITE").exchange();
        assertThat(suites).bodyJson().extractingPath("$.totalElements").isEqualTo(0);
    }

    @Test
    void invalidQueriesAreRejected() {
        assertThat(mvc.get().uri("/api/runs?targetId=1")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri("/api/runs?kind=FOO")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri("/api/runs?size=500")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri("/api/runs?projectId=999999")).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.get().uri("/api/runs/999999")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void projectFilterShowsOnlyRunsThatTouchedTheProject() {
        runTest(createTest("A", "/accounts"));
        Project titan = projectRepository.save(new Project("Titan", null));

        assertThat(mvc.get().uri("/api/runs?projectId={p}", titan.getId()))
                .bodyJson().extractingPath("$.totalElements").isEqualTo(0);
        assertThat(mvc.get().uri("/api/runs?projectId={p}", payHub.getId()))
                .bodyJson().extractingPath("$.totalElements").isEqualTo(1);
        // Filtre yoksa tüm projelerin çalıştırmaları.
        assertThat(mvc.get().uri("/api/runs")).bodyJson().extractingPath("$.totalElements").isEqualTo(1);
    }

    @Test
    void historySurvivesDeletingTheTestAndTheEnvironment() {
        long a = createTest("Silinecek", "/accounts");
        runTest(a);

        assertThat(mvc.delete().uri("/api/projects/{p}/test-cases/{id}", payHub.getId(), a))
                .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.delete().uri("/api/projects/{p}/environments/{id}", payHub.getId(), dev.getId()))
                .hasStatus(HttpStatus.NO_CONTENT);

        MvcTestResult list = mvc.get().uri("/api/runs?projectId={p}", payHub.getId()).exchange();
        assertThat(list).bodyJson().extractingPath("$.items[0].targetName").isEqualTo("Silinecek");
        assertThat(list).bodyJson().extractingPath("$.items[0].environmentName").isEqualTo("DEV");
        assertThat(list).bodyJson().extractingPath("$.items[0].environmentId").isNull();
    }

    @Test
    void cardDataIsMaskedInResponseAndInHistory() throws Exception {
        long cards = createTest("Kartlar", "/cards");

        MvcTestResult run = runTest(cards);
        String body = run.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).doesNotContain("4111 1111 1111 1111").doesNotContain("\\\"cvv\\\": \\\"123\\\"");
        assertThat(run).bodyJson().extractingPath("$.exchange.body").asString()
                .contains("**** **** **** 1111")
                .contains("\"cvv\": \"***\"")
                // Luhn'dan geçmeyen uzun sayı kart sanılmaz.
                .contains("4111111111111112");

        // Veritabanında da maskesiz kart verisi yok.
        String stored = runRecordRepository.findAll().getFirst().getResult();
        assertThat(stored).doesNotContain("4111 1111 1111 1111").contains("**** **** **** 1111");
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

    // Senaryo ve takım aynı gövdeyi alır: {"name": ..., "testCaseIds": [...]}
    private long create(String resource, String name, long... testCaseIds) {
        StringBuilder ids = new StringBuilder();
        for (long id : testCaseIds) {
            ids.append(ids.isEmpty() ? "" : ",").append(id);
        }
        MvcTestResult result = mvc.post().uri("/api/" + resource)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"" + name + "\", \"testCaseIds\": [" + ids + "]}")
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private MvcTestResult runTest(long testCaseId) {
        MvcTestResult result = post("/api/projects/{p}/test-cases/{id}/run", testCaseId);
        assertThat(result).hasStatusOk();
        return result;
    }

    private MvcTestResult post(String uri, long id) {
        return mvc.post().uri(uri, payHub.getId(), id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environmentId\": " + dev.getId() + "}")
                .exchange();
    }

    /** Senaryo ve takım: proje başına ortam haritası ister. */
    private MvcTestResult runAll(String uri, long id) {
        return mvc.post().uri(uri, id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environments\": {\"" + payHub.getId() + "\": " + dev.getId() + "}}")
                .exchange();
    }

    private static long idFrom(MvcTestResult result) {
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }
}
