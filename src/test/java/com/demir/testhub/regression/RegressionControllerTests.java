package com.demir.testhub.regression;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentRepository;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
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
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regresyonun uçtan uca testi: ilk başarılı çalıştırma referans olur, sonra yanıt değişince test kalır,
 * yeni yanıt kabul edilince (ya da referans silinince) yeniden geçer.
 * Hedef API: 127.0.0.1'de, yanıtı testin değiştirebildiği küçük bir HTTP sunucusu.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RegressionControllerTests {

    private static final String ORIGINAL = """
            {"id": "PAY-1", "status": "COMPLETED", "amount": 10.50, "traceId": "t-1"}
            """;

    private static HttpServer server;
    private static final AtomicReference<String> responseBody = new AtomicReference<>();

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;

    private Project payHub;
    private Environment dev;

    @Autowired
    RegressionControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                              EnvironmentRepository environmentRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/payments/", exchange -> {
            byte[] bytes = responseBody.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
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
        projectRepository.deleteAll();
        responseBody.set(ORIGINAL);
        payHub = projectRepository.save(new Project("PayHub", null));
        dev = environmentRepository.save(new Environment(payHub, "DEV", "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @Test
    void firstPassingRunBecomesBaselineAndLaterChangesAreRegressions() {
        long id = createTest(true, "[\"$.traceId\"]");

        // 1. İlk çalıştırma: referans yok → bu yanıt referans olur, test geçer.
        MvcTestResult first = run(id);
        assertThat(first).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(first).bodyJson().extractingPath("$.regression.status").isEqualTo("BASELINE_CREATED");

        // 2. Aynı yanıt (yalnızca yok sayılan traceId farklı) → regresyon yok.
        responseBody.set("{\"id\": \"PAY-1\", \"status\": \"COMPLETED\", \"amount\": 10.5, \"traceId\": \"t-2\"}");
        MvcTestResult same = run(id);
        assertThat(same).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(same).bodyJson().extractingPath("$.regression.status").isEqualTo("PASSED");
        assertThat(same).bodyJson().extractingPath("$.regression.differences").asArray().isEmpty();

        // 3. Durum değişti, amount silindi → test kalır, farklar listelenir. Doğrulamalar (status 200) yine geçer.
        responseBody.set("{\"id\": \"PAY-1\", \"status\": \"FAILED\", \"traceId\": \"t-3\"}");
        MvcTestResult changed = run(id);
        assertThat(changed).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(changed).bodyJson().extractingPath("$.assertions[0].passed").isEqualTo(true);
        assertThat(changed).bodyJson().extractingPath("$.regression.status").isEqualTo("FAILED");
        assertThat(changed).bodyJson().extractingPath("$.regression.differences[0].type").isEqualTo("CHANGED");
        assertThat(changed).bodyJson().extractingPath("$.regression.differences[0].path").isEqualTo("$.status");
        assertThat(changed).bodyJson().extractingPath("$.regression.differences[1].type").isEqualTo("MISSING");
        assertThat(changed).bodyJson().extractingPath("$.regression.differences[1].path").isEqualTo("$.amount");

        // Referans değişmedi: hâlâ otomatik oluşturulan ilk yanıt.
        MvcTestResult baselines = mvc.get().uri(baselinesUri(id)).exchange();
        assertThat(baselines).bodyJson().extractingPath("$.length()").isEqualTo(1);
        assertThat(baselines).bodyJson().extractingPath("$[0].environmentName").isEqualTo("DEV");
        assertThat(baselines).bodyJson().extractingPath("$[0].sourceRunId").isNull();

        // 4. Değişiklik bilerek yapılmış: son çalıştırmayı yeni referans kabul et.
        long lastRunId = lastRunId(id);
        // Çalıştırma yanıtı kendi geçmiş kaydının id'sini taşır: ekran "bunu referans yap" düğmesinde kullanır.
        assertThat(changed).bodyJson().extractingPath("$.runId").asNumber().isEqualTo((int) lastRunId);
        MvcTestResult accepted = mvc.post().uri(baselinesUri(id))
                .contentType(MediaType.APPLICATION_JSON).content("{\"runId\": " + lastRunId + "}").exchange();
        assertThat(accepted).hasStatusOk();
        assertThat(accepted).bodyJson().extractingPath("$.sourceRunId").asNumber().isEqualTo((int) lastRunId);

        MvcTestResult afterAccept = run(id);
        assertThat(afterAccept).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(afterAccept).bodyJson().extractingPath("$.regression.status").isEqualTo("PASSED");
        assertThat(afterAccept).bodyJson().extractingPath("$.regression.baselineSourceRunId")
                .asNumber().isEqualTo((int) lastRunId);

        // 5. Yeni alan eklenmesi kırıcı değil: gösterilir ama test geçer.
        responseBody.set("{\"id\": \"PAY-1\", \"status\": \"FAILED\", \"traceId\": \"t-4\", \"currency\": \"TRY\"}");
        MvcTestResult added = run(id);
        assertThat(added).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(added).bodyJson().extractingPath("$.regression.status").isEqualTo("PASSED");
        assertThat(added).bodyJson().extractingPath("$.regression.differences[0].type").isEqualTo("ADDED");
    }

    @Test
    void deletingBaselineLetsNextPassingRunBecomeTheNewOne() {
        long id = createTest(true, "[]");
        run(id);

        assertThat(mvc.delete().uri(baselinesUri(id) + "/" + dev.getId())).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.get().uri(baselinesUri(id))).bodyJson().extractingPath("$.length()").isEqualTo(0);
        assertThat(mvc.delete().uri(baselinesUri(id) + "/" + dev.getId())).hasStatus(HttpStatus.NOT_FOUND);

        responseBody.set("{\"totally\": \"different\"}");
        assertThat(run(id)).bodyJson().extractingPath("$.regression.status").isEqualTo("BASELINE_CREATED");
    }

    @Test
    void failingTestDoesNotBecomeBaseline() {
        long id = createTest(true, "[]", "{\"type\": \"JSON_PATH\", \"target\": \"$.status\", \"operator\": \"EQUALS\", \"expected\": \"PENDING\"}");

        MvcTestResult result = run(id);

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.regression.status").isEqualTo("NOT_COMPARED");
        assertThat(mvc.get().uri(baselinesUri(id))).bodyJson().extractingPath("$.length()").isEqualTo(0);
    }

    @Test
    void regressionIsOffByDefault() {
        long id = createTest(false, "[]");

        MvcTestResult result = run(id);

        assertThat(result).bodyJson().extractingPath("$.regression").isNull();
        assertThat(mvc.get().uri(baselinesUri(id))).bodyJson().extractingPath("$.length()").isEqualTo(0);
    }

    @Test
    void runOfAnotherTestCannotBecomeBaseline() {
        long first = createTest(true, "[]");
        long second = createTest(true, "[]");
        run(first);

        MvcTestResult result = mvc.post().uri(baselinesUri(second))
                .contentType(MediaType.APPLICATION_JSON).content("{\"runId\": " + lastRunId(first) + "}").exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void invalidIgnorePathIsRejectedOnSave() {
        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-cases", payHub.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Hatalı", "method": "GET", "path": "/payments/PAY-1",
                         "regressionEnabled": true, "regressionIgnorePaths": ["$..id"]}
                        """)
                .exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
    }

    private int testCounter;

    private long createTest(boolean regression, String ignorePaths, String... assertions) {
        String assertionJson = assertions.length == 0
                ? "{\"type\": \"STATUS\", \"operator\": \"EQUALS\", \"expected\": \"200\"}"
                : String.join(",", assertions);
        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-cases", payHub.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Ödeme sorgula %d", "method": "GET", "path": "/payments/PAY-1",
                         "assertions": [%s], "regressionEnabled": %s, "regressionIgnorePaths": %s}
                        """.formatted(++testCounter, assertionJson, regression, ignorePaths))
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.regressionEnabled").isEqualTo(regression);
        return ((Number) JsonPath.read(body(result), "$.id")).longValue();
    }

    private MvcTestResult run(long testCaseId) {
        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-cases/{id}/run", payHub.getId(), testCaseId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environmentId\": " + dev.getId() + "}")
                .exchange();
        assertThat(result).hasStatusOk();
        return result;
    }

    private long lastRunId(long testCaseId) {
        MvcTestResult runs = mvc.get().uri("/api/projects/{p}/runs?kind=TEST&targetId={t}", payHub.getId(), testCaseId)
                .exchange();
        return ((Number) JsonPath.read(body(runs), "$.items[0].id"))
                .longValue();
    }

    private static String body(MvcTestResult result) {
        try {
            return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private String baselinesUri(long testCaseId) {
        return "/api/projects/" + payHub.getId() + "/test-cases/" + testCaseId + "/baselines";
    }
}
