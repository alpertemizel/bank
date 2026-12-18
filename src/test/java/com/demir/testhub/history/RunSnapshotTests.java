package com.demir.testhub.history;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.dataset.DatasetRepository;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Çalıştırmanın anlık görüntüsü (Faz 5a, V24): her çalıştırma kullandığı tanımların değişmez bir kopyasını saklar.
 * Hedef: 127.0.0.1'de küçük bir sahte servis (diğer çalıştırma testleriyle aynı yöntem).
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RunSnapshotTests {

    private static final String API_KEY = "gizli-anahtar-7f3a9c";
    private static final String PASSWORD = "Parola-123-gizli";

    private static HttpServer server;

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final RunRecordRepository runRecordRepository;
    private final ScenarioRepository scenarioRepository;
    private final TestSuiteRepository testSuiteRepository;
    private final DatasetRepository datasetRepository;
    private final JdbcClient jdbcClient;

    private Project payHub;
    private Environment dev;

    @Autowired
    RunSnapshotTests(MockMvcTester mvc, ProjectRepository projectRepository,
                     EnvironmentRepository environmentRepository, RunRecordRepository runRecordRepository,
                     ScenarioRepository scenarioRepository, TestSuiteRepository testSuiteRepository,
                     DatasetRepository datasetRepository, JdbcClient jdbcClient) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.runRecordRepository = runRecordRepository;
        this.scenarioRepository = scenarioRepository;
        this.testSuiteRepository = testSuiteRepository;
        this.datasetRepository = datasetRepository;
        this.jdbcClient = jdbcClient;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        // "/accounts" ile başlayan her yol (ör. /accounts/v2) buraya düşer.
        server.createContext("/accounts", exchange -> respond(exchange, 200, "{\"id\": \"ACC-1\"}"));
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
        // Senaryo, takım ve çok projeli çalıştırma kayıtları projeyle birlikte silinmez (V14); veri setini senaryo
        // kullanır. Çalıştırma kayıtları silinince kopyaları da silinir (ON DELETE CASCADE).
        scenarioRepository.deleteAll();
        testSuiteRepository.deleteAll();
        runRecordRepository.deleteAll();
        datasetRepository.deleteAll();
        projectRepository.deleteAll();
        payHub = projectRepository.save(new Project("PayHub", null));
        dev = environmentRepository.save(new Environment(payHub, "DEV", "http://127.0.0.1:" + server.getAddress().getPort()));
        assertThat(mvc.put().uri("/api/projects/{p}/environments/{id}/variables", payHub.getId(), dev.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"variables": [
                          {"name": "currency", "value": "KGS", "secret": false},
                          {"name": "apiKey", "value": "%s", "secret": true},
                          {"name": "unused", "value": "kullanılmıyor", "secret": false}
                        ]}""".formatted(API_KEY))).hasStatusOk();
    }

    @Test
    void scenarioRunKeepsTheDefinitionItRanWithEvenAfterTheTestChanges() {
        long accounts = createTest("Hesaplar", "/accounts");
        long scenarioId = createScenario("Akış", accounts);

        long first = runScenario(scenarioId, "{}");
        MvcTestResult snapshot = getSnapshot(first);

        assertThat(snapshot).hasStatusOk();
        assertThat(snapshot).bodyJson().extractingPath("$.runId").isEqualTo((int) first);
        assertThat(snapshot).bodyJson().extractingPath("$.previousRunId").isNull();
        assertThat(snapshot).bodyJson().extractingPath("$.snapshot.formatVersion").isEqualTo(1);
        assertThat(snapshot).bodyJson().extractingPath("$.snapshot.definition.name").isEqualTo("Akış");
        assertThat(snapshot).bodyJson().extractingPath("$.snapshot.definition.steps[0].testCaseId")
                .isEqualTo((int) accounts);
        assertThat(snapshot).bodyJson().extractingPath("$.snapshot.definition.steps[0].type").isEqualTo("REQUEST");
        assertThat(snapshot).bodyJson().extractingPath(testCase(accounts) + ".path").isEqualTo("/accounts");
        assertThat(snapshot).bodyJson().extractingPath(testCase(accounts) + ".headers[0].value")
                .isEqualTo("{{secret.apiKey}}");
        String environment = "$.snapshot.environments['" + payHub.getId() + "']";
        assertThat(snapshot).bodyJson().extractingPath(environment + ".name").isEqualTo("DEV");
        assertThat(snapshot).bodyJson().extractingPath(environment + ".projectName").isEqualTo("PayHub");
        assertThat(snapshot).bodyJson().extractingPath(environment + ".baseUrl").asString().startsWith("http://127.0.0.1:");
        // Yalnızca kullanılan değişkenler, ada göre sıralı; gizli olanın değeri yok.
        assertThat(snapshot).bodyJson().extractingPath(environment + ".variables[*].name").asArray()
                .containsExactly("apiKey", "currency");
        assertThat(snapshot).bodyJson().extractingPath(environment + ".variables[0].secret").isEqualTo(true);
        assertThat(snapshot).bodyJson().extractingPath(environment + ".variables[0].value").isNull();
        assertThat(snapshot).bodyJson().extractingPath(environment + ".variables[1].value").isEqualTo("KGS");
        assertThat(snapshot).bodyText().doesNotContain(API_KEY);

        // Test değişir; yeni çalıştırma yeni tanımla, eski kopya olduğu gibi kalır.
        updateTestPath(accounts, "Hesaplar", "/accounts/v2");
        long second = runScenario(scenarioId, "{}");

        MvcTestResult newer = getSnapshot(second);
        assertThat(newer).bodyJson().extractingPath(testCase(accounts) + ".path").isEqualTo("/accounts/v2");
        assertThat(newer).bodyJson().extractingPath("$.previousRunId").isEqualTo((int) first);
        assertThat(newer).bodyJson().extractingPath("$.previousStartedAt").isNotNull();
        assertThat(getSnapshot(first)).bodyJson().extractingPath(testCase(accounts) + ".path").isEqualTo("/accounts");

        // Veritabanındaki kopyada da sır yok.
        String stored = jdbcClient.sql("select cast(content as text) from run_snapshot where run_id = ?")
                .param(first).query(String.class).single();
        assertThat(stored).doesNotContain(API_KEY);
    }

    @Test
    void datasetRowsAreKeptAndSecretLikeVariablesAreMasked() {
        long transfer = createTest("Transfer", "/accounts", """
                "queryParams": [{"name": "amount", "value": "{{data.amount}}"}],
                "headers": [{"name": "X-Pass", "value": "{{password}}"}],""");
        long datasetId = created(mvc.post().uri("/api/datasets").contentType(MediaType.APPLICATION_JSON).content("""
                {"name": "Tutarlar", "columns": ["amount"], "rows": [{"amount": "100"}, {"amount": "250"}]}
                """).exchange());
        long scenarioId = created(mvc.post().uri("/api/scenarios").contentType(MediaType.APPLICATION_JSON).content("""
                {"name": "Veri setli", "datasetId": %d, "testCaseIds": [%d],
                 "defaultVariables": {"channel": "MOBILE"}}
                """.formatted(datasetId, transfer)).exchange());

        long runId = runScenario(scenarioId, "{\"password\": \"" + PASSWORD + "\"}");
        MvcTestResult snapshot = getSnapshot(runId);

        assertThat(snapshot).bodyJson().extractingPath("$.snapshot.definition.datasetId").isEqualTo((int) datasetId);
        assertThat(snapshot).bodyJson().extractingPath("$.snapshot.dataset.name").isEqualTo("Tutarlar");
        assertThat(snapshot).bodyJson().extractingPath("$.snapshot.dataset.rows[*].amount").asArray()
                .containsExactly("100", "250");
        assertThat(snapshot).bodyJson().extractingPath("$.snapshot.variables.channel").isEqualTo("MOBILE");
        assertThat(snapshot).bodyJson().extractingPath("$.snapshot.variables.password").isEqualTo("****");
        assertThat(snapshot).bodyText().doesNotContain(PASSWORD);
    }

    @Test
    void suiteAndSingleTestRunsAlsoKeepSnapshots() {
        long a = createTest("A", "/accounts");
        long b = createTest("B", "/accounts");
        long suiteId = created(mvc.post().uri("/api/test-suites").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Regresyon\", \"testCaseIds\": [" + b + ", " + a + "]}").exchange());

        MvcTestResult suiteRun = mvc.post().uri("/api/test-suites/{id}/run", suiteId)
                .contentType(MediaType.APPLICATION_JSON).content(environments()).exchange();
        assertThat(suiteRun).hasStatusOk();
        MvcTestResult suite = getSnapshot(runIdFrom(suiteRun));
        assertThat(suite).bodyJson().extractingPath("$.snapshot.definition.name").isEqualTo("Regresyon");
        assertThat(suite).bodyJson().extractingPath("$.snapshot.definition.testCaseIds").asArray()
                .containsExactly((int) b, (int) a);
        assertThat(suite).bodyJson().extractingPath(testCase(a) + ".name").isEqualTo("A");
        assertThat(suite).bodyJson().extractingPath("$.snapshot.dataset").isNull();

        MvcTestResult testRun = mvc.post().uri("/api/projects/{p}/test-cases/{id}/run", payHub.getId(), a)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environmentId\": " + dev.getId() + ", \"variables\": {\"note\": \"deneme\"}}")
                .exchange();
        assertThat(testRun).hasStatusOk();
        MvcTestResult single = getSnapshot(runIdFrom(testRun));
        assertThat(single).bodyJson().extractingPath("$.snapshot.definition").isNull();
        assertThat(single).bodyJson().extractingPath(testCase(a) + ".name").isEqualTo("A");
        assertThat(single).bodyJson().extractingPath("$.snapshot.environments['" + payHub.getId() + "'].projectName")
                .isEqualTo("PayHub");
        assertThat(single).bodyJson().extractingPath("$.snapshot.variables.note").isEqualTo("deneme");
    }

    @Test
    void snapshotCannotBeChangedButIsDeletedWithTheRun() {
        long accounts = createTest("Hesaplar", "/accounts");
        long runId = runScenario(createScenario("Akış", accounts), "{}");

        // Veritabanına doğrudan bağlanan biri de kopyayı değiştiremez (tetikleyici, V24).
        assertThatThrownBy(() -> jdbcClient.sql("update run_snapshot set content = '{}' where run_id = ?")
                .param(runId).update())
                .hasMessageContaining("run_snapshot kayıtları değiştirilemez");

        runRecordRepository.deleteById(runId);
        assertThat(jdbcClient.sql("select count(*) from run_snapshot where run_id = ?").param(runId)
                .query(Long.class).single()).isZero();
    }

    @Test
    void runsBeforeSnapshotsHaveNoneAndUnknownRunsAre404() {
        // Kopya saklanmaya başlamadan önceki bir çalıştırma: kayıt var, kopya yok.
        long id = runRecordRepository.nextId();
        runRecordRepository.save(new RunRecord(id, payHub, RunKind.TEST, 1L, "Eski", dev.getId(), "DEV",
                Instant.now(), 5, true, 1, 1, "{}"));

        MvcTestResult old = getSnapshot(id);
        assertThat(old).hasStatusOk();
        assertThat(old).bodyJson().extractingPath("$.snapshot").isNull();
        assertThat(old).bodyJson().extractingPath("$.previousRunId").isNull();

        assertThat(getSnapshot(999_999_999L)).hasStatus(HttpStatus.NOT_FOUND);
    }

    // --- yardımcılar ---

    private static String testCase(long id) {
        return "$.snapshot.testCases['" + id + "']";
    }

    /** {{env.currency}} ve {{secret.apiKey}} kullanan bir GET testi. */
    private long createTest(String name, String path) {
        return createTest(name, path, """
                "queryParams": [{"name": "currency", "value": "{{env.currency}}"}],
                "headers": [{"name": "X-Api-Key", "value": "{{secret.apiKey}}"}],""");
    }

    /** @param request queryParams/headers alanları, sonunda virgülle */
    private long createTest(String name, String path, String request) {
        return created(mvc.post().uri("/api/projects/{p}/test-cases", payHub.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "%s", "method": "GET", "path": "%s", %s
                         "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}]}
                        """.formatted(name, path, request))
                .exchange());
    }

    private void updateTestPath(long id, String name, String path) {
        assertThat(mvc.put().uri("/api/projects/{p}/test-cases/{id}", payHub.getId(), id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "%s", "method": "GET", "path": "%s",
                         "queryParams": [{"name": "currency", "value": "{{env.currency}}"}],
                         "headers": [{"name": "X-Api-Key", "value": "{{secret.apiKey}}"}],
                         "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}]}
                        """.formatted(name, path))).hasStatusOk();
    }

    private long createScenario(String name, long... testCaseIds) {
        StringBuilder ids = new StringBuilder();
        for (long id : testCaseIds) {
            ids.append(ids.isEmpty() ? "" : ",").append(id);
        }
        return created(mvc.post().uri("/api/scenarios").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"" + name + "\", \"testCaseIds\": [" + ids + "]}").exchange());
    }

    /** @param variables başlangıç değişkenleri, JSON nesnesi */
    private long runScenario(long scenarioId, String variables) {
        MvcTestResult result = mvc.post().uri("/api/scenarios/{id}/run", scenarioId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environments\": {\"" + payHub.getId() + "\": " + dev.getId() + "}, \"variables\": "
                        + variables + "}")
                .exchange();
        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        return runIdFrom(result);
    }

    private String environments() {
        return "{\"environments\": {\"" + payHub.getId() + "\": " + dev.getId() + "}}";
    }

    private MvcTestResult getSnapshot(long runId) {
        return mvc.get().uri("/api/runs/{id}/snapshot", runId).exchange();
    }

    private static long runIdFrom(MvcTestResult result) {
        Number runId = com.jayway.jsonpath.JsonPath.read(contentOf(result), "$.runId");
        return runId.longValue();
    }

    private static String contentOf(MvcTestResult result) {
        try {
            return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static long created(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }
}
