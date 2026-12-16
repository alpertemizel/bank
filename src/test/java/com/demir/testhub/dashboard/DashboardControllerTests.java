package com.demir.testhub.dashboard;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.history.RunKind;
import com.demir.testhub.history.RunRecord;
import com.demir.testhub.history.RunRecordRepository;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.jayway.jsonpath.JsonPath;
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

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Dashboard sayılarının testi. Geçmiş kayıtları doğrudan veritabanına yazılır: tarihleri (dün, 40 gün önce)
 * ve sonuçları elle seçebilmek için. Sonuç JSON'ları yalnızca dashboard'un okuduğu alanları içerir.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DashboardControllerTests {

    private static final ZoneId ZONE = ZoneId.of("Europe/Istanbul");

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final RunRecordRepository runRecordRepository;

    private Project payHub;
    private Project titan;
    private long t1;
    private long t2;
    private long t3;

    @Autowired
    DashboardControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                             RunRecordRepository runRecordRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.runRecordRepository = runRecordRepository;
    }

    @BeforeEach
    void setUp() {
        projectRepository.deleteAll();
        payHub = projectRepository.save(new Project("PayHub", null));
        titan = projectRepository.save(new Project("Titan", null));
        t1 = createTest(payHub, "Ödeme sorgula");
        t2 = createTest(payHub, "Ödeme oluştur");
        t3 = createTest(payHub, "İade");
        long t4 = createTest(titan, "Hesap bakiyesi");

        // t1: önce geçti, bugün kaldı → kalan
        save(payHub, RunKind.TEST, t1, at(2, 10), true, "{\"passed\": true, \"exchange\": {\"durationMs\": 100}}");
        save(payHub, RunKind.TEST, t1, at(0, 2), false, "{\"passed\": false, \"exchange\": {\"durationMs\": 300}}");
        // Hedef id 0: hiçbir gerçek senaryoya/sete denk gelmez (id'ler 1'den başlar).
        // Takım dün: t2 ve t1 geçti (t1'in bugünkü tek çalıştırması daha yeni, o sayılır)
        save(payHub, RunKind.SUITE, 0, at(1, 10), true, """
                {"results": [{"testCaseId": %d, "passed": true, "exchange": {"durationMs": 200}},
                             {"testCaseId": %d, "passed": true, "exchange": {"durationMs": 150}}]}
                """.formatted(t2, t1));
        // Senaryo bugün: t2 kaldı (takımdan yeni → t2 kalan); t3 adımı atlandı (result null → sayılmaz)
        save(payHub, RunKind.SCENARIO, 0, at(0, 1), false, """
                {"steps": [{"testCaseId": %d, "result": {"passed": false, "exchange": {"durationMs": 400}}},
                           {"testCaseId": %d, "result": null}]}
                """.formatted(t2, t3));
        // t3 dün tek başına geçti
        save(payHub, RunKind.TEST, t3, at(1, 12), true, "{\"passed\": true, \"exchange\": {\"durationMs\": 50}}");
        // t4: 40 gün önce → 30 günlük dönemin dışında, "çalışmadı" sayılır
        save(titan, RunKind.TEST, t4, at(40, 10), true, "{\"passed\": true, \"exchange\": {\"durationMs\": 999}}");
    }

    @Test
    void summarizesRunsTestStatusAndResponseTimesForAllProjects() {
        MvcTestResult result = mvc.get().uri("/api/dashboard?days=30&tz=Europe/Istanbul").exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.summary.totalRuns").isEqualTo(5);
        assertThat(result).bodyJson().extractingPath("$.summary.passedRuns").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.summary.failedRuns").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.summary.successRate").isEqualTo(0.6);
        // 100, 300, 200, 150, 400, 50 → ortalama 200 (40 gün önceki 999 dönem dışında)
        assertThat(result).bodyJson().extractingPath("$.summary.avgResponseMs").isEqualTo(200);

        assertThat(result).bodyJson().extractingPath("$.tests.total").isEqualTo(4);
        assertThat(result).bodyJson().extractingPath("$.tests.passing").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.tests.failing").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.tests.notRun").isEqualTo(1);

        // 30 gün = 30 nokta, son nokta bugün: 2 kalan (t1 testi ve senaryo)
        assertThat(result).bodyJson().extractingPath("$.daily.length()").isEqualTo(30);
        assertThat(result).bodyJson().extractingPath("$.daily[29].date").isEqualTo(LocalDate.now(ZONE).toString());
        assertThat(result).bodyJson().extractingPath("$.daily[29].failed").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.daily[29].passed").isEqualTo(0);
        assertThat(result).bodyJson().extractingPath("$.daily[0].passed").isEqualTo(0);
        assertThat(result).bodyJson().extractingPath("$.daily[0].avgResponseMs").isNull();
    }

    // Veri setli senaryoda adım sonuçları iterasyonların içinde. Aynı test bir satırda geçip diğerinde kalırsa
    // o çalıştırmanın sonucu "kaldı" sayılır.
    @Test
    void datasetIterationsCountAsTestResultsAndAFailureWinsWithinTheRun() {
        save(payHub, RunKind.SCENARIO, 0, at(0, 0), false, """
                {"steps": [], "iterations": [
                   {"index": 1, "status": "PASSED", "steps": [
                      {"testCaseId": %1$d, "result": {"passed": true, "exchange": {"durationMs": 70}}}]},
                   {"index": 2, "status": "FAILED", "steps": [
                      {"testCaseId": %1$d, "result": {"passed": false, "exchange": {"durationMs": 90}}}]},
                   {"index": 3, "status": "SKIPPED", "steps": []}]}
                """.formatted(t3));

        MvcTestResult result = mvc.get().uri("/api/dashboard?days=30&tz=Europe/Istanbul").exchange();

        assertThat(result).hasStatusOk();
        // t3 dün tek başına geçmişti; bugünkü veri setli çalıştırmada bir satırda kaldı → artık kalan.
        assertThat(result).bodyJson().extractingPath("$.tests.passing").isEqualTo(0);
        assertThat(result).bodyJson().extractingPath("$.tests.failing").isEqualTo(3);
        // 100, 300, 200, 150, 400, 50, 70, 90 → ortalama 170
        assertThat(result).bodyJson().extractingPath("$.summary.avgResponseMs").isEqualTo(170);
    }

    @Test
    void previousPeriodOfTheSameLengthIsReturnedForComparison() {
        // 10 gün önce: son 7 günün dışında, ondan önceki 7 günün (7–13 gün önce) içinde
        save(payHub, RunKind.TEST, t3, at(10, 10), false, "{\"passed\": false, \"exchange\": {\"durationMs\": 80}}");

        MvcTestResult week = mvc.get().uri("/api/dashboard?days=7&tz=Europe/Istanbul").exchange();

        assertThat(week).bodyJson().extractingPath("$.summary.totalRuns").isEqualTo(5);
        assertThat(week).bodyJson().extractingPath("$.previous.totalRuns").isEqualTo(1);
        assertThat(week).bodyJson().extractingPath("$.previous.successRate").isEqualTo(0.0);
        assertThat(week).bodyJson().extractingPath("$.previous.p95ResponseMs").isEqualTo(80);
        assertThat(week).bodyJson().extractingPath("$.previous.failingTests").isEqualTo(1);
    }

    @Test
    void scenariosAndSuitesAreListedFailingFirstWithTheirLastTenResults() {
        long scenario = create("/api/scenarios", "Ödeme akışı", t1, t2);
        long suite = create("/api/test-suites", "Ödeme seti", t1, t3);
        long idle = create("/api/scenarios", "Hiç çalışmayan", t3);
        // Senaryo 11 gün boyunca her gün bir kez: çift günlerde geçti, dün (1 gün önce) kaldı
        for (int daysAgo = 11; daysAgo >= 1; daysAgo--) {
            save(payHub, RunKind.SCENARIO, scenario, at(daysAgo, 9), daysAgo % 2 == 0, "{\"steps\": []}");
        }
        save(payHub, RunKind.SUITE, suite, at(0, 3), true, "{\"results\": []}");

        MvcTestResult result = mvc.get().uri("/api/dashboard?days=7&tz=Europe/Istanbul").exchange();
        assertThat(result).hasStatusOk();
        String body = body(result);

        // Sıra: kalan senaryo, geçen set, hiç çalışmamış senaryo (başka testlerden kalanlar araya girebilir)
        java.util.List<String> keys = JsonPath.read(body, "$.targets[*].kind");
        java.util.List<Number> ids = JsonPath.read(body, "$.targets[*].id");
        java.util.List<String> order = new java.util.ArrayList<>();
        for (int i = 0; i < keys.size(); i++) {
            order.add(keys.get(i) + ":" + ids.get(i).longValue());
        }
        assertThat(order.indexOf("SCENARIO:" + scenario)).isLessThan(order.indexOf("SUITE:" + suite));
        assertThat(order.indexOf("SUITE:" + suite)).isLessThan(order.indexOf("SCENARIO:" + idle));

        String s = "$.targets[?(@.kind == 'SCENARIO' && @.id == " + scenario + ")]";
        assertThat(JsonPath.<java.util.List<Boolean>>read(body, s + ".lastPassed")).containsExactly(false);
        // Dönem (son 7 gün = 0–6 gün önce): 6 çalıştırma, 2–4–6 gün öncekiler geçti
        assertThat(JsonPath.<java.util.List<Number>>read(body, s + ".runs").getFirst().intValue()).isEqualTo(6);
        assertThat(JsonPath.<java.util.List<Number>>read(body, s + ".passedRuns").getFirst().intValue()).isEqualTo(3);
        // Son 10, eskiden yeniye: 10 gün önce (geçti) ... dün (kaldı); 11 gün önceki dışarıda
        java.util.List<java.util.List<Boolean>> recent = JsonPath.read(body, s + ".recent");
        assertThat(recent.getFirst()).hasSize(10).startsWith(true).endsWith(false);

        String i = "$.targets[?(@.kind == 'SCENARIO' && @.id == " + idle + ")]";
        assertThat(JsonPath.<java.util.List<Object>>read(body, i + ".lastPassed")).containsExactly((Object) null);
        assertThat(JsonPath.<java.util.List<java.util.List<Boolean>>>read(body, i + ".recent").getFirst()).isEmpty();
    }

    @Test
    void projectFilterAndPeriodScopeEverything() {
        MvcTestResult titanOnly = mvc.get().uri("/api/dashboard?projectId={p}&days=30", titan.getId()).exchange();

        assertThat(titanOnly).bodyJson().extractingPath("$.summary.totalRuns").isEqualTo(0);
        assertThat(titanOnly).bodyJson().extractingPath("$.summary.successRate").isNull();
        assertThat(titanOnly).bodyJson().extractingPath("$.tests.total").isEqualTo(1);
        assertThat(titanOnly).bodyJson().extractingPath("$.tests.notRun").isEqualTo(1);

        // 60 gün: 40 gün önceki Titan çalıştırması da dönemde
        MvcTestResult longer = mvc.get().uri("/api/dashboard?projectId={p}&days=60", titan.getId()).exchange();
        assertThat(longer).bodyJson().extractingPath("$.summary.totalRuns").isEqualTo(1);
        assertThat(longer).bodyJson().extractingPath("$.tests.passing").isEqualTo(1);
    }

    @Test
    void invalidParametersAreRejected() {
        assertThat(mvc.get().uri("/api/dashboard?days=0")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri("/api/dashboard?days=366")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri("/api/dashboard?tz=Mars/Base")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri("/api/dashboard?projectId=999999")).hasStatus(HttpStatus.NOT_FOUND);
    }

    /** daysAgo gün önce, o günün yerel saatiyle hour:00. */
    private static Instant at(int daysAgo, int hour) {
        return LocalDate.now(ZONE).minusDays(daysAgo).atTime(hour, 0).atZone(ZONE).toInstant();
    }

    private void save(Project project, RunKind kind, long targetId, Instant startedAt, boolean passed, String result) {
        runRecordRepository.save(new RunRecord(runRecordRepository.nextId(), project, kind, targetId, "hedef", null, "DEV", startedAt, 10,
                passed, passed ? 1 : 0, 1, result));
    }

    /** Senaryo ya da test seti oluşturur; adı benzersiz olsun diye sonuna sayı eklenir. */
    private long create(String uri, String name, long... testCaseIds) {
        String ids = java.util.Arrays.stream(testCaseIds).mapToObj(String::valueOf)
                .collect(java.util.stream.Collectors.joining(","));
        MvcTestResult result = mvc.post().uri(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"" + name + " " + System.nanoTime() + "\", \"testCaseIds\": [" + ids + "]}")
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return ((Number) JsonPath.read(body(result), "$.id")).longValue();
    }

    private static String body(MvcTestResult result) {
        try {
            return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private long createTest(Project project, String name) {
        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-cases", project.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"" + name + "\", \"method\": \"GET\", \"path\": \"/x\"}")
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        try {
            String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
            return ((Number) JsonPath.read(body, "$.id")).longValue();
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
