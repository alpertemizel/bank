package com.demir.testhub.scenario;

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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Faz 4b "Sorgula" (Poll Until) adımı uçtan uca. Sahte servis her işin kaçıncı kez sorulduğunu sayar:
 *   /jobs/fast   ilk 2 sorguda PENDING, 3.'den itibaren COMPLETED
 *   /jobs/now    hemen COMPLETED
 *   /jobs/late   ilk sorguda 404 (kaynak henüz yok, status alanı da yok), sonra COMPLETED
 *   /jobs/never  hep PENDING
 *
 * Senaryonun süre sınırı 4 sn: sorgulamanın bu sınıra takılması da denenebilsin. Aralık en az 1 sn olduğundan
 * testler birkaç saniye sürer.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true",
        "testhub.limits.max-run-duration=4s"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PollStepTests {

    private static HttpServer server;
    // İş adı → kaç kez soruldu. ConcurrentHashMap: sahte servis istekleri kendi iş parçacığında karşılıyor.
    private static final Map<String, AtomicInteger> CALLS = new ConcurrentHashMap<>();

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final ScenarioRepository scenarioRepository;

    private Project bank;
    private Environment dev;

    @Autowired
    PollStepTests(MockMvcTester mvc, ProjectRepository projectRepository, EnvironmentRepository environmentRepository,
                  ScenarioRepository scenarioRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.scenarioRepository = scenarioRepository;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/jobs/", exchange -> {
            String job = exchange.getRequestURI().getPath().replace("/jobs/", "");
            int call = CALLS.computeIfAbsent(job, k -> new AtomicInteger()).incrementAndGet();
            boolean done = switch (job) {
                case "fast" -> call >= 3;
                case "now" -> true;
                case "late" -> call >= 2;
                default -> false;
            };
            if (job.equals("late") && !done) {
                respond(exchange, 404, "{\"error\": \"not found\"}");
            } else {
                respond(exchange, 200, "{\"status\": \"" + (done ? "COMPLETED" : "PENDING") + "\", \"amount\": 150}");
            }
        });
        server.createContext("/payments", exchange -> respond(exchange, 201, "{\"id\": \"PAY-1\"}"));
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
        CALLS.clear();
        scenarioRepository.deleteAll();
        projectRepository.deleteAll();
        bank = projectRepository.save(new Project("Bank", null));
        dev = environmentRepository.save(new Environment(bank, "DEV", "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    // İş 3. sorguda biter. Her sorguda koşulun değerleri görünür; sonraki adım SON yanıttan çekilen değeri kullanır.
    @Test
    void pollsUntilTheConditionHoldsAndTheNextStepSeesTheLastResponse() {
        long job = jobTest("fast", "");
        long scenarioId = createScenario("""
                {"name": "Asenkron iş", "steps": [
                  %s,
                  {"type": "SET_VARIABLE", "key": "hesapla",
                   "assignments": [{"name": "iki", "formula": "{{steps.durum.amount}} * 2"}]}]}
                """.formatted(pollStep(job, 1000, 3000)));

        MvcTestResult scenario = mvc.get().uri("/api/scenarios/{id}", scenarioId).exchange();
        assertThat(scenario).bodyJson().extractingPath("$.steps[0].type").isEqualTo("POLL");
        assertThat(scenario).bodyJson().extractingPath("$.steps[0].untilCondition")
                .isEqualTo("{{steps.durum.status}} == 'COMPLETED'");
        assertThat(scenario).bodyJson().extractingPath("$.steps[0].pollIntervalMs").isEqualTo(1000);
        assertThat(scenario).bodyJson().extractingPath("$.steps[0].outputs").asArray()
                .containsExactly("httpStatus", "status", "amount");

        MvcTestResult result = run(scenarioId);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.steps[0].status").isEqualTo("PASSED");
        assertThat(result).bodyJson().extractingPath("$.steps[0].message").asString()
                .startsWith("Koşul 3. sorguda sağlandı");
        assertThat(result).bodyJson().extractingPath("$.steps[0].poll.satisfied").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.steps[0].poll.count").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.steps[0].poll.attempts[0].values")
                .isEqualTo("PENDING == 'COMPLETED'");
        assertThat(result).bodyJson().extractingPath("$.steps[0].poll.attempts[0].holds").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.steps[0].poll.attempts[2].values")
                .isEqualTo("COMPLETED == 'COMPLETED'");
        assertThat(result).bodyJson().extractingPath("$.steps[0].poll.attempts[2].holds").isEqualTo(true);
        // Yalnızca son yanıt tam saklanır.
        assertThat(result).bodyJson().extractingPath("$.steps[0].result.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.steps[0].result.exchange.body").asString()
                .contains("COMPLETED");
        assertThat(result).bodyJson().extractingPath("$.steps[1].variables[0].value").isEqualTo("300");
        assertThat(CALLS.get("fast").get()).isEqualTo(3);
    }

    // Kaynak henüz yokken 404 dönen servis: status alanı yok, koşul hesaplanamaz → "henüz değil", sorgulama sürer.
    @Test
    void aConditionThatCannotBeEvaluatedYetCountsAsNotYet() {
        long scenarioId = createScenario("{\"name\": \"Geç oluşan\", \"steps\": [" + pollStep(jobTest("late", ""), 1000, 3000) + "]}");

        MvcTestResult result = run(scenarioId);

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.steps[0].poll.count").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.steps[0].poll.attempts[0].httpStatus").isEqualTo(404);
        assertThat(result).bodyJson().extractingPath("$.steps[0].poll.attempts[0].error").asString()
                .contains("steps.durum.status");
        assertThat(result).bodyJson().extractingPath("$.steps[0].poll.attempts[1].httpStatus").isEqualTo(200);
    }

    // Süre dolunca adım son değerle kalır; sonraki adım çalışmaz.
    @Test
    void pollingGivesUpAfterTheTimeoutWithTheLastValue() {
        long job = jobTest("never", "");
        long scenarioId = createScenario("""
                {"name": "Bitmeyen iş", "steps": [%s, {"type": "DELAY", "delayMs": 1}]}
                """.formatted(pollStep(job, 1000, 2000)));

        MvcTestResult result = run(scenarioId);

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.steps[0].status").isEqualTo("FAILED");
        assertThat(result).bodyJson().extractingPath("$.steps[0].message")
                .isEqualTo("Koşul 2 sn içinde sağlanmadı (2 sorgu). Son sorguda: PENDING == 'COMPLETED'");
        assertThat(result).bodyJson().extractingPath("$.steps[0].poll.satisfied").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.steps[0].result.exchange.status").isEqualTo(200);
        assertThat(result).bodyJson().extractingPath("$.steps[1].status").isEqualTo("SKIPPED");
        // Süre sınırına değil kendi süresine takıldı.
        assertThat(result).bodyJson().extractingPath("$.stopReason").isNull();
    }

    // Koşul sağlandı ama son yanıtın doğrulaması kaldı: adım kalır, nedeni mesajda.
    @Test
    void theAssertionsOfTheFinalResponseDecideTheResult() {
        long job = jobTest("now", ", {\"type\": \"JSON_PATH\", \"target\": \"$.amount\", \"operator\": \"EQUALS\", \"expected\": \"999\"}");
        long scenarioId = createScenario("{\"name\": \"Tutar yanlış\", \"steps\": [" + pollStep(job, 1000, 3000) + "]}");

        MvcTestResult result = run(scenarioId);

        assertThat(result).bodyJson().extractingPath("$.steps[0].status").isEqualTo("FAILED");
        assertThat(result).bodyJson().extractingPath("$.steps[0].message").asString()
                .startsWith("Koşul 1. sorguda sağlandı").endsWith("ama doğrulamalar kaldı.");
        assertThat(result).bodyJson().extractingPath("$.steps[0].poll.count").isEqualTo(1);
    }

    // Senaryonun süre sınırı (4 sn) yeni bir sorguya yetmezse sorgulama durur ve nedeni senaryoda da görünür.
    @Test
    void pollingStopsWhenTheScenarioDeadlineCannotFitAnotherWait() {
        long job = jobTest("never", "");
        long scenarioId = createScenario("""
                {"name": "Sınıra takılan", "steps": [%s, {"type": "DELAY", "delayMs": 1}]}
                """.formatted(pollStep(job, 1000, 60000)));

        MvcTestResult result = run(scenarioId);

        assertThat(result).bodyJson().extractingPath("$.steps[0].status").isEqualTo("FAILED");
        assertThat(result).bodyJson().extractingPath("$.steps[0].message").asString()
                .startsWith("Senaryonun süre sınırı yeni bir sorguya yetmediği için sorgulama durdu");
        assertThat(result).bodyJson().extractingPath("$.stopReason")
                .isEqualTo("Süre sınırı (4 sn) 1 sn beklemeye yetmiyor; kalan 1 adım çalıştırılmadı.");
        assertThat(result).bodyJson().extractingPath("$.steps[1].status").isEqualTo("SKIPPED");
    }

    @Test
    void pollStepsAreValidatedOnSave() {
        long job = jobTest("fast", "");
        long pay = createTest("""
                {"name": "Ödeme oluştur", "method": "POST", "path": "/payments", "body": "{}",
                 "extractions": [{"variable": "status", "source": "JSON_PATH", "expression": "$.id"}]}
                """);

        // Veriyi değiştiren istek tekrar tekrar gönderilemez.
        assertBadRequest(save(pollStep(pay, 1000, 3000)), "testi POST isteği gönderiyor");
        assertBadRequest(save(pollStep(job, 500, 3000)), "sorgulama aralığı 1 ile 60 sn arasında olmalı");
        assertBadRequest(save(pollStep(job, 2000, 1000)), "en uzun sorgulama süresi aralıktan (2000 ms) kısa olamaz");
        assertBadRequest(save(pollStep(job, 1000, 300_001)), "en fazla 5 dk");
        assertBadRequest(save("{\"type\": \"POLL\", \"testCaseId\": " + job + ", \"key\": \"durum\", "
                + "\"pollIntervalMs\": 1000, \"pollTimeoutMs\": 3000}"), "sorgulamanın bitme koşulu yazılmalı");
        assertBadRequest(save(pollStep(job, "{{env.hedef}} == 'X'")), "{{env.hedef}} burada kullanılamaz");
        // Bitme koşulu adımın KENDİ çıktısını kullanabilir, ama olmayan bir çıktıyı değil.
        assertBadRequest(save(pollStep(job, "{{steps.durum.yok}} == 1")),
                "'durum' adımının testi ('İş durumu fast') 'yok' değişkenini yanıttan çekmiyor. Çıktıları: httpStatus, status, amount.");

        // Sorgula adımında kullanılan GET testi sonradan POST yapılamaz.
        createScenario("{\"name\": \"S\", \"steps\": [" + pollStep(job, 1000, 3000) + "]}");
        MvcTestResult changed = mvc.put().uri("/api/projects/{p}/test-cases/{id}", bank.getId(), job)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"İş durumu fast\", \"method\": \"POST\", \"path\": \"/jobs/fast\", \"body\": \"{}\"}")
                .exchange();
        assertThat(changed).hasStatus(HttpStatus.CONFLICT);
        assertThat(changed).bodyJson().extractingPath("$.detail").asString().contains("'Sorgula' adımıyla");
    }

    // ---- yardımcılar ----

    private static String pollStep(long testCaseId, int intervalMs, int timeoutMs) {
        return """
                {"type": "POLL", "testCaseId": %d, "key": "durum",
                 "untilCondition": "{{steps.durum.status}} == 'COMPLETED'",
                 "pollIntervalMs": %d, "pollTimeoutMs": %d}""".formatted(testCaseId, intervalMs, timeoutMs);
    }

    private static String pollStep(long testCaseId, String until) {
        return """
                {"type": "POLL", "testCaseId": %d, "key": "durum", "untilCondition": "%s",
                 "pollIntervalMs": 1000, "pollTimeoutMs": 3000}""".formatted(testCaseId, until);
    }

    /** GET /jobs/{job}: durum kodunu doğrular, status ve amount'u çeker; ek doğrulama verilebilir. */
    private long jobTest(String job, String extraAssertion) {
        return createTest("""
                {"name": "İş durumu %s", "method": "GET", "path": "/jobs/%s",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}%s],
                 "extractions": [{"variable": "status", "source": "JSON_PATH", "expression": "$.status"},
                                 {"variable": "amount", "source": "JSON_PATH", "expression": "$.amount"}]}
                """.formatted(job, job, extraAssertion));
    }

    private long createTest(String json) {
        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-cases", bank.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private MvcTestResult save(String step) {
        return mvc.post().uri("/api/scenarios").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Geçersiz\", \"steps\": [" + step + "]}").exchange();
    }

    private long createScenario(String json) {
        MvcTestResult result = mvc.post().uri("/api/scenarios").contentType(MediaType.APPLICATION_JSON)
                .content(json).exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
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

    private static long idFrom(MvcTestResult result) {
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }
}
