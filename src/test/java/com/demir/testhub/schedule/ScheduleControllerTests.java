package com.demir.testhub.schedule;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditEvent;
import com.demir.testhub.audit.AuditEventRepository;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.CurrentActor;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentRepository;
import com.demir.testhub.history.RunRecord;
import com.demir.testhub.history.RunRecordRepository;
import com.demir.testhub.history.RunTrigger;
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
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Zamanlanmış çalıştırma: CRUD, cron kuralları ve zamanlayıcının kendisi.
 *
 * Arka plandaki zamanlayıcı (ScheduleTicker) bu testlerde KAPALI (testhub.schedule.enabled=false):
 * 30 saniyede bir kendiliğinden çalışıp testin beklediği zamanlamayı ondan önce alabilirdi.
 * Onun yerine "zamanı gelmiş" durumu elle kurup ScheduleRunner.runDue'yu doğrudan çağırıyoruz.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true",
        "testhub.schedule.enabled=false"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ScheduleControllerTests {

    // Gece 02:00: test sırasında kendiliğinden vakti gelmez.
    private static final String NIGHTLY = "0 0 2 * * *";

    private static HttpServer server;

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final RunScheduleRepository scheduleRepository;
    private final RunRecordRepository runRecordRepository;
    private final AuditEventRepository auditEventRepository;
    private final ScheduleRunner runner;
    private final TestSuiteRepository testSuiteRepository;
    private final ScenarioRepository scenarioRepository;

    private Project payHub;
    private Environment dev;

    @Autowired
    ScheduleControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                            EnvironmentRepository environmentRepository, RunScheduleRepository scheduleRepository,
                            RunRecordRepository runRecordRepository, AuditEventRepository auditEventRepository,
                            ScheduleRunner runner, TestSuiteRepository testSuiteRepository,
                            ScenarioRepository scenarioRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.scheduleRepository = scheduleRepository;
        this.runRecordRepository = runRecordRepository;
        this.auditEventRepository = auditEventRepository;
        this.runner = runner;
        this.testSuiteRepository = testSuiteRepository;
        this.scenarioRepository = scenarioRepository;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/accounts", exchange -> respond(exchange, 200, "{\"id\": \"ACC-1\"}"));
        server.createContext("/broken", exchange -> respond(exchange, 500, "{\"error\": \"boom\"}"));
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
        // Takımlar ve zamanlamalar projeye bağlı değil (V14); takımı silmek zamanlamasını da siler (ON DELETE CASCADE).
        // Böylece önceki testten vakti gelmiş zamanlama kalmaz. Çok projeli çalıştırma kayıtları da projeyle silinmez.
        testSuiteRepository.deleteAll();
        scenarioRepository.deleteAll();
        runRecordRepository.deleteAll();
        projectRepository.deleteAll();
        payHub = projectRepository.save(new Project("PayHub", null));
        dev = environmentRepository.save(new Environment(payHub, "DEV", "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @Test
    void createNormalizesCronAndComputesNextRun() {
        long suiteId = createSuite("Regresyon", createTest("Hesaplar", "/accounts"));

        // 5 alanlı (saniyesiz) ifade, saat dilimi verilmeden.
        MvcTestResult created = save(schedule("Gece", suiteId, "30 2 * * MON-FRI", null, true));

        assertThat(created).hasStatus(HttpStatus.CREATED);
        assertThat(created).bodyJson().extractingPath("$.cron").isEqualTo("0 30 2 * * MON-FRI");
        assertThat(created).bodyJson().extractingPath("$.timeZone").isEqualTo("Europe/Istanbul");
        assertThat(created).bodyJson().extractingPath("$.suiteName").isEqualTo("Regresyon");
        assertThat(created).bodyJson().extractingPath("$.environments[0].environmentName").isEqualTo("DEV");
        assertThat(created).bodyJson().extractingPath("$.environments[0].projectName").isEqualTo("PayHub");
        assertThat(created).bodyJson().extractingPath("$.enabled").isEqualTo(true);
        assertThat(created).bodyJson().extractingPath("$.lastStatus").isNull();

        RunSchedule saved = scheduleRepository.findById(idFrom(created)).orElseThrow();
        assertThat(saved.getNextRunAt()).isAfter(Instant.now()).isBefore(Instant.now().plus(Duration.ofDays(4)));

        MvcTestResult list = mvc.get().uri("/api/schedules").exchange();
        assertThat(list).bodyJson().extractingPath("$[0].name").isEqualTo("Gece");
    }

    @Test
    void disabledScheduleHasNoNextRunUntilEnabled() {
        long suiteId = createSuite("Regresyon", createTest("Hesaplar", "/accounts"));
        long id = idFrom(save(schedule("Gece", suiteId, NIGHTLY, "UTC", false)));
        assertThat(scheduleRepository.findById(id).orElseThrow().getNextRunAt()).isNull();

        MvcTestResult enabled = mvc.put().uri("/api/schedules/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(schedule("Gece", suiteId, NIGHTLY, "UTC", true))
                .exchange();

        assertThat(enabled).hasStatusOk();
        assertThat(enabled).bodyJson().extractingPath("$.nextRunAt").asString().endsWith("T02:00:00Z");
    }

    @Test
    void invalidSchedulesAreRejected() {
        long suiteId = createSuite("Regresyon", createTest("Hesaplar", "/accounts"));
        save(schedule("Gece", suiteId, NIGHTLY, null, true));

        assertThat(save(schedule("Bozuk", suiteId, "her gece", null, true))).hasStatus(HttpStatus.BAD_REQUEST);
        // Her dakika: min-interval (5 dk) altında.
        MvcTestResult tooOften = save(schedule("Sık", suiteId, "0 * * * * *", null, true));
        assertThat(tooOften).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(tooOften).bodyJson().extractingPath("$.detail").asString().contains("çok sık");
        // 30 Şubat hiç gelmez.
        assertThat(save(schedule("Hiç", suiteId, "0 0 2 30 2 *", null, true))).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save(schedule("Dilim", suiteId, NIGHTLY, "Mars/Olympus", true))).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save(schedule("Gece", suiteId, NIGHTLY, null, true))).hasStatus(HttpStatus.CONFLICT);
        assertThat(save(schedule("Yok", 999999, NIGHTLY, null, true))).hasStatus(HttpStatus.NOT_FOUND);

        // Takımdaki proje (PayHub) için ortam seçilmedi → 400; başka projenin ortamı verildi → 404.
        Project titan = projectRepository.save(new Project("Titan", null));
        Environment titanDev = environmentRepository.save(new Environment(titan, "DEV", "http://127.0.0.1:1"));
        assertThat(save("""
                {"name": "X", "suiteId": %d, "environments": {"%d": %d}, "cron": "%s"}
                """.formatted(suiteId, titan.getId(), titanDev.getId(), NIGHTLY)))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("""
                {"name": "X", "suiteId": %d, "environments": {"%d": %d}, "cron": "%s"}
                """.formatted(suiteId, payHub.getId(), titanDev.getId(), NIGHTLY)))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void previewShowsUpcomingRuns() {
        MvcTestResult preview = mvc.get().uri("/api/schedules/preview")
                .param("cron", "0 9 * * *")
                .param("timeZone", "Europe/Istanbul")
                .exchange();

        assertThat(preview).hasStatusOk();
        assertThat(preview).bodyJson().extractingPath("$.cron").isEqualTo("0 0 9 * * *");
        assertThat(preview).bodyJson().extractingPath("$.nextRuns.length()").isEqualTo(5);
        // İstanbul 09:00 = UTC 06:00 (Türkiye yaz saati uygulamıyor, yıl boyu UTC+3).
        assertThat(preview).bodyJson().extractingPath("$.nextRuns[0]").asString().endsWith("T06:00:00Z");

        assertThat(mvc.get().uri("/api/schedules/preview").param("cron", "x y z")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void dueScheduleRunsTheSuiteAndIsRecordedAsScheduled() {
        long ok = createTest("Hesaplar", "/accounts");
        long broken = createTest("Bozuk", "/broken");
        long passingId = idFrom(save(schedule("Geçen", createSuite("İyi", ok), NIGHTLY, null, true)));
        long failingId = idFrom(save(schedule("Kalan", createSuite("Kötü", ok, broken), NIGHTLY, null, true)));
        makeDue(passingId, Duration.ofMinutes(1));
        makeDue(failingId, Duration.ofMinutes(1));
        long lastAuditId = lastAuditId();

        int ran = runner.runDue(Instant.now());

        assertThat(ran).isEqualTo(2);
        RunSchedule passing = scheduleRepository.findById(passingId).orElseThrow();
        assertThat(passing.getLastStatus()).isEqualTo(ScheduleStatus.PASSED);
        assertThat(passing.getLastRunAt()).isNotNull();
        // Sonraki çalışma ileriye alındı: aynı tur ya da bir sonraki tur onu tekrar çalıştırmaz.
        assertThat(passing.getNextRunAt()).isAfter(Instant.now());
        assertThat(scheduleRepository.findById(failingId).orElseThrow().getLastStatus()).isEqualTo(ScheduleStatus.FAILED);

        // Geçmişte "zamanlanmış" olarak görünür.
        RunRecord record = runRecordRepository.findById(passing.getLastRunId()).orElseThrow();
        assertThat(record.getTrigger()).isEqualTo(RunTrigger.SCHEDULE);
        assertThat(record.getTargetName()).isEqualTo("İyi");
        MvcTestResult history = mvc.get().uri("/api/runs/{id}", record.getId()).exchange();
        assertThat(history).bodyJson().extractingPath("$.summary.trigger").isEqualTo("SCHEDULE");

        // Denetim kaydında işlemi yapan kullanıcı değil sistem.
        List<AuditEvent> runs = auditEventRepository.findAll().stream()
                .filter(e -> e.getId() > lastAuditId && e.getAction() == AuditAction.RUN)
                .toList();
        assertThat(runs).hasSize(2).allSatisfy(e -> {
            assertThat(e.getActor()).isEqualTo(CurrentActor.SYSTEM);
            assertThat(e.getTargetType()).isEqualTo(AuditTargetType.TEST_SUITE);
            assertThat(e.getDetails()).startsWith("Zamanlanmış;");
        });

        // Vakti gelmiş başka bir şey kalmadı.
        assertThat(runner.runDue(Instant.now())).isZero();
    }

    @Test
    void missedRunsAreRunOnlyOnce() {
        long id = idFrom(save(schedule("Gece", createSuite("İyi", createTest("Hesaplar", "/accounts")),
                NIGHTLY, null, true)));
        // Uygulama 3 gün kapalı kalmış gibi: 3 gece kaçırıldı.
        makeDue(id, Duration.ofDays(3));

        assertThat(runner.runDue(Instant.now())).isEqualTo(1);
        assertThat(runRecordRepository.findAll()).hasSize(1);
    }

    @Test
    void scheduleWithMissingVariableIsRejectedWhenSaved() throws Exception {
        MvcTestResult test = mvc.post().uri("/api/projects/{p}/test-cases", payHub.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Bölge", "method": "GET", "path": "/accounts",
                         "queryParams": [{"name": "region", "value": "{{region}}"}]}
                        """)
                .exchange();
        MvcTestResult suite = mvc.post().uri("/api/test-suites").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Bölgeli\", \"testCaseIds\": [" + idFrom(test) + "],"
                        + " \"defaultVariables\": {\"region\": \"tr\"}}")
                .exchange();
        long suiteId = idFrom(suite);
        // API artık varsayılansız kaydetmez; kural öncesinden kalmış eski bir takım gibi varsayılanı doğrudan siliyoruz.
        var old = testSuiteRepository.findById(suiteId).orElseThrow();
        old.setDefaultVariables(Map.of());
        testSuiteRepository.save(old);
        String withoutVariables = schedule("Gece", suiteId, NIGHTLY, null, true);

        // Gece çalışıp ERROR almaktansa kaydederken söylenir.
        MvcTestResult rejected = save(withoutVariables);
        assertThat(rejected).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(rejected.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("Zamanlamada eksik değişken: region");

        // Zamanlamanın kendi değişkeni yeterli.
        assertThat(save(withoutVariables.replace("\"enabled\"", "\"variables\": {\"region\": \"tr\"}, \"enabled\"")))
                .hasStatus(HttpStatus.CREATED);
    }

    @Test
    void scheduleThatCannotStartIsRecordedAsError() {
        long id = idFrom(save(schedule("Gece", createSuite("İyi", createTest("Hesaplar", "/accounts")),
                NIGHTLY, null, true)));
        RunSchedule schedule = scheduleRepository.findById(id).orElseThrow();
        // API bu değişkeni kabul etmezdi; çalıştırma anındaki denetimin de yakaladığını görmek için doğrudan yazıyoruz.
        schedule.setVariables(Map.of("geçersiz-ad", "x"));
        schedule.setNextRunAt(Instant.now().minusSeconds(60));
        scheduleRepository.save(schedule);

        assertThat(runner.runDue(Instant.now())).isEqualTo(1);

        RunSchedule after = scheduleRepository.findById(id).orElseThrow();
        assertThat(after.getLastStatus()).isEqualTo(ScheduleStatus.ERROR);
        assertThat(after.getLastRunId()).isNull();
        assertThat(after.getLastMessage()).contains("Geçersiz değişken adı");
        assertThat(after.getNextRunAt()).isAfter(Instant.now());
        assertThat(runRecordRepository.findAll()).isEmpty();
    }

    @Test
    void suiteAndEnvironmentUsedByScheduleCannotBeDeleted() {
        long suiteId = createSuite("Regresyon", createTest("Hesaplar", "/accounts"));
        long id = idFrom(save(schedule("Gece", suiteId, NIGHTLY, null, true)));

        assertThat(mvc.delete().uri("/api/test-suites/{id}", suiteId)).hasStatus(HttpStatus.CONFLICT);
        assertThat(mvc.delete().uri("/api/projects/{p}/environments/{id}", payHub.getId(), dev.getId()))
                .hasStatus(HttpStatus.CONFLICT);
        assertThat(mvc.delete().uri("/api/projects/{p}", payHub.getId())).hasStatus(HttpStatus.CONFLICT);

        assertThat(mvc.delete().uri("/api/schedules/{id}", id)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.delete().uri("/api/test-suites/{id}", suiteId)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.delete().uri("/api/projects/{p}", payHub.getId())).hasStatus(HttpStatus.NO_CONTENT);
    }

    // --- Senaryo zamanlaması (V17) ---

    @Test
    void dueScenarioScheduleRunsTheScenarioWithChainedVariables() {
        // 1. adım yanıttan accountId'yi çeker, 2. adım onu path'te kullanır: takımda olmayan zincirleme.
        long scenarioId = createScenario("Hesap akışı", createAccountTest(), createAccountDetailTest());
        MvcTestResult created = save(scenarioSchedule("Gece akış", scenarioId));
        assertThat(created).hasStatus(HttpStatus.CREATED);
        assertThat(created).bodyJson().extractingPath("$.scenarioName").isEqualTo("Hesap akışı");
        assertThat(created).bodyJson().extractingPath("$.suiteId").isNull();
        long id = idFrom(created);
        makeDue(id, Duration.ofMinutes(1));

        assertThat(runner.runDue(Instant.now())).isEqualTo(1);

        RunSchedule schedule = scheduleRepository.findById(id).orElseThrow();
        assertThat(schedule.getLastStatus()).isEqualTo(ScheduleStatus.PASSED);
        RunRecord record = runRecordRepository.findById(schedule.getLastRunId()).orElseThrow();
        assertThat(record.getTrigger()).isEqualTo(RunTrigger.SCHEDULE);
        assertThat(record.getTargetName()).isEqualTo("Hesap akışı");
        assertThat(mvc.get().uri("/api/runs/{id}", record.getId())).bodyJson()
                .extractingPath("$.summary.kind").isEqualTo("SCENARIO");
    }

    @Test
    void scheduleNeedsExactlyOneOfSuiteOrScenario() {
        long testId = createTest("Hesaplar", "/accounts");
        long suiteId = createSuite("Regresyon", testId);
        long scenarioId = createScenario("Akış", testId);
        String both = """
                {"name": "X", "suiteId": %d, "scenarioId": %d, "environments": {"%d": %d}, "cron": "%s"}
                """.formatted(suiteId, scenarioId, payHub.getId(), dev.getId(), NIGHTLY);
        String neither = """
                {"name": "X", "environments": {"%d": %d}, "cron": "%s"}
                """.formatted(payHub.getId(), dev.getId(), NIGHTLY);

        assertThat(save(both)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save(neither)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save(scenarioSchedule("X", 999_999))).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void scenarioScheduleWithMissingVariableIsRejectedWhenSaved() throws Exception {
        // Detay adımı tek başına: accountId'yi üreten adım yok, dışarıdan verilmeli.
        MvcTestResult scenario = mvc.post().uri("/api/scenarios").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Yarım akış\", \"testCaseIds\": [" + createAccountDetailTest() + "],"
                        + " \"defaultVariables\": {\"accountId\": \"ACC-1\"}}")
                .exchange();
        assertThat(scenario).hasStatus(HttpStatus.CREATED);
        long scenarioId = idFrom(scenario);
        // API varsayılansız kaydetmez; kural öncesinden kalmış eski bir senaryo gibi varsayılanı doğrudan siliyoruz.
        var old = scenarioRepository.findById(scenarioId).orElseThrow();
        old.setDefaultVariables(Map.of());
        scenarioRepository.save(old);

        MvcTestResult missing = save(scenarioSchedule("Gece", scenarioId));
        assertThat(missing).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(missing.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("Zamanlamada eksik değişken: accountId");

        String withVariable = """
                {"name": "Gece", "scenarioId": %d, "environments": {"%d": %d}, "cron": "%s",
                 "variables": {"accountId": "ACC-1"}}
                """.formatted(scenarioId, payHub.getId(), dev.getId(), NIGHTLY);
        assertThat(save(withVariable)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void scenarioUsedByScheduleCannotBeDeleted() {
        long scenarioId = createScenario("Akış", createTest("Hesaplar", "/accounts"));
        long id = idFrom(save(scenarioSchedule("Gece", scenarioId)));

        assertThat(mvc.delete().uri("/api/scenarios/{id}", scenarioId)).hasStatus(HttpStatus.CONFLICT);

        assertThat(mvc.delete().uri("/api/schedules/{id}", id)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.delete().uri("/api/scenarios/{id}", scenarioId)).hasStatus(HttpStatus.NO_CONTENT);
    }

    private String scenarioSchedule(String name, long scenarioId) {
        return """
                {"name": "%s", "scenarioId": %d, "environments": {"%d": %d}, "cron": "%s"}
                """.formatted(name, scenarioId, payHub.getId(), dev.getId(), NIGHTLY);
    }

    /** GET /accounts → {"id": "ACC-1"}; id'yi accountId değişkenine çeker. */
    private long createAccountTest() {
        return createTestJson("""
                {"name": "Hesap oluştur", "method": "GET", "path": "/accounts",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}],
                 "extractions": [{"variable": "accountId", "source": "JSON_PATH", "expression": "$.id"}]}
                """);
    }

    /** GET /accounts/{id}, id = {{accountId}}: accountId bir önceki adımdan ya da dışarıdan gelmeli. */
    private long createAccountDetailTest() {
        return createTestJson("""
                {"name": "Hesap detayı", "method": "GET", "path": "/accounts/{id}", "pathParams": {"id": "{{accountId}}"},
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}]}
                """);
    }

    private long createTestJson(String json) {
        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-cases", payHub.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private long createScenario(String name, long... testCaseIds) {
        StringBuilder ids = new StringBuilder();
        for (long id : testCaseIds) {
            ids.append(ids.isEmpty() ? "" : ",").append(id);
        }
        MvcTestResult result = mvc.post().uri("/api/scenarios")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"" + name + "\", \"testCaseIds\": [" + ids + "]}")
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private void makeDue(long id, Duration ago) {
        RunSchedule schedule = scheduleRepository.findById(id).orElseThrow();
        schedule.setNextRunAt(Instant.now().minus(ago));
        scheduleRepository.save(schedule);
    }

    private String schedule(String name, long suiteId, String cron, String timeZone, boolean enabled) {
        String zone = timeZone == null ? "null" : "\"" + timeZone + "\"";
        return """
                {"name": "%s", "suiteId": %d, "environments": {"%d": %d}, "cron": "%s", "timeZone": %s,
                 "enabled": %s}
                """.formatted(name, suiteId, payHub.getId(), dev.getId(), cron, zone, enabled);
    }

    private MvcTestResult save(String json) {
        return mvc.post().uri("/api/schedules")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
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

    private long lastAuditId() {
        return auditEventRepository.findAll().stream().mapToLong(AuditEvent::getId).max().orElse(0);
    }

    private static long idFrom(MvcTestResult result) {
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }
}
