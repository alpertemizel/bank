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

    private Project payHub;
    private Environment dev;

    @Autowired
    ScheduleControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                            EnvironmentRepository environmentRepository, RunScheduleRepository scheduleRepository,
                            RunRecordRepository runRecordRepository, AuditEventRepository auditEventRepository,
                            ScheduleRunner runner) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.scheduleRepository = scheduleRepository;
        this.runRecordRepository = runRecordRepository;
        this.auditEventRepository = auditEventRepository;
        this.runner = runner;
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
        // Projeyle birlikte zamanlamalar da silinir (ON DELETE CASCADE); önceki testten vakti gelmiş zamanlama kalmaz.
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
        assertThat(created).bodyJson().extractingPath("$.environmentName").isEqualTo("DEV");
        assertThat(created).bodyJson().extractingPath("$.enabled").isEqualTo(true);
        assertThat(created).bodyJson().extractingPath("$.lastStatus").isNull();

        RunSchedule saved = scheduleRepository.findById(idFrom(created)).orElseThrow();
        assertThat(saved.getNextRunAt()).isAfter(Instant.now()).isBefore(Instant.now().plus(Duration.ofDays(4)));

        MvcTestResult list = mvc.get().uri("/api/projects/{p}/schedules", payHub.getId()).exchange();
        assertThat(list).bodyJson().extractingPath("$[0].name").isEqualTo("Gece");
    }

    @Test
    void disabledScheduleHasNoNextRunUntilEnabled() {
        long suiteId = createSuite("Regresyon", createTest("Hesaplar", "/accounts"));
        long id = idFrom(save(schedule("Gece", suiteId, NIGHTLY, "UTC", false)));
        assertThat(scheduleRepository.findById(id).orElseThrow().getNextRunAt()).isNull();

        MvcTestResult enabled = mvc.put().uri("/api/projects/{p}/schedules/{id}", payHub.getId(), id)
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

        // Başka projenin takımı kullanılamaz.
        Project titan = projectRepository.save(new Project("Titan", null));
        Environment titanDev = environmentRepository.save(new Environment(titan, "DEV", "http://127.0.0.1:1"));
        assertThat(mvc.post().uri("/api/projects/{p}/schedules", titan.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "X", "suiteId": %d, "environmentId": %d, "cron": "%s"}
                        """.formatted(suiteId, titanDev.getId(), NIGHTLY)))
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
        MvcTestResult history = mvc.get().uri("/api/projects/{p}/runs/{id}", payHub.getId(), record.getId()).exchange();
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

        assertThat(mvc.delete().uri("/api/projects/{p}/test-suites/{id}", payHub.getId(), suiteId))
                .hasStatus(HttpStatus.CONFLICT);
        assertThat(mvc.delete().uri("/api/projects/{p}/environments/{id}", payHub.getId(), dev.getId()))
                .hasStatus(HttpStatus.CONFLICT);

        assertThat(mvc.delete().uri("/api/projects/{p}/schedules/{id}", payHub.getId(), id))
                .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.delete().uri("/api/projects/{p}/test-suites/{id}", payHub.getId(), suiteId))
                .hasStatus(HttpStatus.NO_CONTENT);

        // Proje ise zamanlamasıyla birlikte silinebilir.
        long suite2 = createSuite("Yeni", createTest("Hesaplar 2", "/accounts"));
        save(schedule("Gece", suite2, NIGHTLY, null, true));
        assertThat(mvc.delete().uri("/api/projects/{p}", payHub.getId())).hasStatus(HttpStatus.NO_CONTENT);
    }

    private void makeDue(long id, Duration ago) {
        RunSchedule schedule = scheduleRepository.findById(id).orElseThrow();
        schedule.setNextRunAt(Instant.now().minus(ago));
        scheduleRepository.save(schedule);
    }

    private String schedule(String name, long suiteId, String cron, String timeZone, boolean enabled) {
        String zone = timeZone == null ? "null" : "\"" + timeZone + "\"";
        return """
                {"name": "%s", "suiteId": %d, "environmentId": %d, "cron": "%s", "timeZone": %s, "enabled": %s}
                """.formatted(name, suiteId, dev.getId(), cron, zone, enabled);
    }

    private MvcTestResult save(String json) {
        return mvc.post().uri("/api/projects/{p}/schedules", payHub.getId())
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
        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-suites", payHub.getId())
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
