package com.demir.testhub.rerun;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentRepository;
import com.demir.testhub.history.RunRecordRepository;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.demir.testhub.scenario.ScenarioRepository;
import com.demir.testhub.suite.TestSuiteRepository;
import com.jayway.jsonpath.JsonPath;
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
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CI'dan çalıştırma, JUnit raporu ve yeniden çalıştırma (Faz 6b) uçtan uca.
 *
 * Sahte servis "/flaky" isteğine status'taki kodla yanıt verir: önce 500 (test kalır), "düzeltilince" 200.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RerunAndCiTests {

    private static HttpServer server;
    private static volatile int status;
    /** Gelen istekler: "/ok", "/flaky?musteri=M-1"... */
    private static final List<String> requests = new CopyOnWriteArrayList<>();

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final RunRecordRepository runRecordRepository;
    private final ScenarioRepository scenarioRepository;
    private final TestSuiteRepository testSuiteRepository;

    private Project payHub;
    private Environment dev;

    @Autowired
    RerunAndCiTests(MockMvcTester mvc, ProjectRepository projectRepository,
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
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI().toString());
            byte[] body = "{\"ok\": true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(exchange.getRequestURI().getPath().equals("/flaky") ? status : 200, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    @BeforeEach
    void setUp() {
        status = 500;
        scenarioRepository.deleteAll();
        testSuiteRepository.deleteAll();
        runRecordRepository.deleteAll();
        projectRepository.deleteAll();
        payHub = projectRepository.save(new Project("PayHub", null));
        dev = environmentRepository.save(new Environment(payHub, "DEV",
                "http://127.0.0.1:" + server.getAddress().getPort()));
        requests.clear();
    }

    @Test
    void ciRunIsMarkedAndItsJUnitReportShowsTheFailure() {
        long suiteId = create("/api/test-suites", "{\"name\": \"Regresyon\", \"testCaseIds\": ["
                + createTest("Sağlam", "/ok") + "," + createTest("Bozuk", "/flaky") + "]}");

        long runId = startedId(post("/api/test-suites/" + suiteId + "/run?async=true&trigger=CI", environments("")));

        String detail = awaitFinished(runId);
        assertThat((String) JsonPath.read(detail, "$.summary.trigger")).isEqualTo("CI");

        MvcTestResult report = mvc.get().uri("/api/runs/{id}/junit", runId).exchange();
        assertThat(report).hasStatusOk();
        assertThat(report.getResponse().getContentType()).startsWith("application/xml");
        assertThat(body(report))
                .contains("<testsuite name=\"Regresyon\" tests=\"2\" failures=\"1\" errors=\"0\" skipped=\"0\"")
                .contains("classname=\"PayHub\" name=\"Sağlam\"")
                .contains("beklenen: 200, gerçek: 500");

        MvcTestResult audit = mvc.get().uri("/api/audit-events?projectId={p}", payHub.getId()).exchange();
        assertThat(body(audit)).contains("CI; Ortam: DEV");
    }

    @Test
    void scheduleTriggerCannotBeClaimedFromOutside() {
        long suiteId = create("/api/test-suites", "{\"name\": \"Regresyon\", \"testCaseIds\": ["
                + createTest("Sağlam", "/ok") + "]}");

        assertThat(post("/api/test-suites/" + suiteId + "/run?trigger=SCHEDULE", environments("")))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(runRecordRepository.count()).isZero();
        assertThat(mvc.get().uri("/api/runs/999999/junit").exchange()).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void onlyFailedTestsAreRerunWithTheSameInputsAndDoNotCountAsTheWholeSuite() {
        long ok = createTest("Sağlam", "/ok");
        long flaky = createTest("Bozuk", "/flaky?musteri={{musteri}}");
        long suiteId = create("/api/test-suites", "{\"name\": \"Regresyon\", \"testCaseIds\": [" + ok + "," + flaky
                + "], \"defaultVariables\": {\"musteri\": \"M-1\"}}");
        long first = startedId(post("/api/test-suites/" + suiteId + "/run?async=true",
                environments(", \"variables\": {\"musteri\": \"M-9\"}")));
        awaitFinished(first);
        requests.clear();
        status = 200;

        long second = startedId(post("/api/runs/" + first + "/rerun?onlyFailed=true", null));

        String detail = awaitFinished(second);
        // Yalnızca kalan test, ilk çalıştırmada girilen değişkenle (varsayılanla değil) çalıştı.
        assertThat(requests).containsExactly("/flaky?musteri=M-9");
        assertThat((Boolean) JsonPath.read(detail, "$.summary.passed")).isTrue();
        assertThat((Integer) JsonPath.read(detail, "$.summary.totalCount")).isEqualTo(1);
        assertThat(((Number) JsonPath.read(detail, "$.summary.rerunOf")).longValue()).isEqualTo(first);
        assertThat((Boolean) JsonPath.read(detail, "$.summary.partial")).isTrue();

        // Setin son durumu hâlâ ilk (tam) çalıştırma; test ise artık geçiyor sayılır.
        String dashboard = body(mvc.get().uri("/api/dashboard?projectId={p}", payHub.getId()).exchange());
        assertThat((Integer) JsonPath.read(dashboard, "$.summary.totalRuns")).isEqualTo(1);
        assertThat(((Number) JsonPath.read(dashboard, "$.targets[0].lastRunId")).longValue()).isEqualTo(first);
        assertThat((Integer) JsonPath.read(dashboard, "$.tests.failing")).isZero();

        // Kalan yok: 409. Kısmi çalıştırmanın düz tekrarı yine aynı tek testi çalıştırır.
        assertThat(post("/api/runs/" + second + "/rerun?onlyFailed=true", null)).hasStatus(HttpStatus.CONFLICT);
        requests.clear();
        awaitFinished(startedId(post("/api/runs/" + second + "/rerun", null)));
        assertThat(requests).hasSize(1);
    }

    @Test
    void changedDefaultsWinOverTheDefaultsOfTheOldRun() {
        long test = createTest("Sağlam", "/ok?musteri={{musteri}}");
        String suite = "{\"name\": \"Regresyon\", \"testCaseIds\": [" + test + "], \"defaultVariables\": {\"musteri\": \"%s\"}}";
        long suiteId = create("/api/test-suites", suite.formatted("ESKI"));
        long first = startedId(post("/api/test-suites/" + suiteId + "/run?async=true", environments("")));
        awaitFinished(first);
        assertThat(mvc.put().uri("/api/test-suites/{id}", suiteId).contentType(MediaType.APPLICATION_JSON)
                .content(suite.formatted("YENI")).exchange()).hasStatusOk();
        requests.clear();

        String detail = awaitFinished(startedId(post("/api/runs/" + first + "/rerun", null)));

        assertThat(requests).containsExactly("/ok?musteri=YENI");
        assertThat((Boolean) JsonPath.read(detail, "$.summary.partial")).isFalse();
    }

    @Test
    void scenariosRerunFromTheStartAndSecretsMustBeGivenAgain() {
        long test = createTest("Token ister", "/ok?t={{accessToken}}");
        long scenarioId = create("/api/scenarios", "{\"name\": \"Akış\", \"steps\": [{\"testCaseId\": " + test
                + ", \"key\": \"ilk\"}]}");
        long first = startedId(post("/api/scenarios/" + scenarioId + "/run?async=true",
                environments(", \"variables\": {\"accessToken\": \"gizli-1\"}")));
        awaitFinished(first);

        MvcTestResult onlyFailed = post("/api/runs/" + first + "/rerun?onlyFailed=true", null);
        assertThat(onlyFailed).hasStatus(HttpStatus.BAD_REQUEST);
        MvcTestResult withoutSecret = post("/api/runs/" + first + "/rerun", null);
        assertThat(withoutSecret).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(withoutSecret).bodyJson().extractingPath("$.detail").asString().contains("accessToken");

        requests.clear();
        awaitFinished(startedId(post("/api/runs/" + first + "/rerun", "{\"variables\": {\"accessToken\": \"gizli-2\"}}")));
        assertThat(requests).containsExactly("/ok?t=gizli-2");
    }

    @Test
    void singleTestsCanBeRerun() {
        long test = createTest("Bozuk", "/flaky");
        long first = startedId(post("/api/projects/" + payHub.getId() + "/test-cases/" + test + "/run?async=true",
                "{\"environmentId\": " + dev.getId() + "}"));
        awaitFinished(first);
        status = 200;

        String detail = awaitFinished(startedId(post("/api/runs/" + first + "/rerun", null)));

        assertThat((Boolean) JsonPath.read(detail, "$.summary.passed")).isTrue();
        assertThat(((Number) JsonPath.read(detail, "$.summary.rerunOf")).longValue()).isEqualTo(first);
    }

    // --- yardımcılar ---

    private String awaitFinished(long runId) {
        Instant giveUp = Instant.now().plus(Duration.ofSeconds(15));
        while (Instant.now().isBefore(giveUp)) {
            String detail = body(mvc.get().uri("/api/runs/{id}", runId).exchange());
            if (!"RUNNING".equals(JsonPath.read(detail, "$.summary.status"))) {
                return detail;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new AssertionError("Çalıştırma #" + runId + " bitmedi");
    }

    /** "/yol?ad=deger" biçimindeki adresin sorgu kısmı testin query alanına yazılır. */
    private long createTest(String name, String url) {
        String[] parts = url.split("[?=]");
        String query = parts.length == 1 ? "[]"
                : "[{\"name\": \"" + parts[1] + "\", \"value\": \"" + parts[2] + "\"}]";
        return create("/api/projects/" + payHub.getId() + "/test-cases", """
                {"name": "%s", "method": "GET", "path": "%s", "queryParams": %s,
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}]}
                """.formatted(name, parts[0], query));
    }

    private long create(String uri, String json) {
        MvcTestResult result = post(uri, json);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }

    private MvcTestResult post(String uri, String json) {
        var request = mvc.post().uri(uri);
        return json == null ? request.exchange() : request.contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    private String environments(String rest) {
        return "{\"environments\": {\"" + payHub.getId() + "\": " + dev.getId() + "}" + rest + "}";
    }

    private static long startedId(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.ACCEPTED);
        return ((Number) JsonPath.read(body(result), "$.runId")).longValue();
    }

    private static String body(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
