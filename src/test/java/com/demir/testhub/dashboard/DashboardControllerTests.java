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
        // Takım dün: t2 ve t1 geçti (t1'in bugünkü tek çalıştırması daha yeni, o sayılır)
        save(payHub, RunKind.SUITE, 1, at(1, 10), true, """
                {"results": [{"testCaseId": %d, "passed": true, "exchange": {"durationMs": 200}},
                             {"testCaseId": %d, "passed": true, "exchange": {"durationMs": 150}}]}
                """.formatted(t2, t1));
        // Senaryo bugün: t2 kaldı (takımdan yeni → t2 kalan); t3 adımı atlandı (result null → sayılmaz)
        save(payHub, RunKind.SCENARIO, 1, at(0, 1), false, """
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

        // En yeni kalan en üstte: t1 (bugün 02:00), sonra t2 (bugün 01:00, senaryo adımı)
        assertThat(result).bodyJson().extractingPath("$.failingTests[0].testCaseId").asNumber().isEqualTo((int) t1);
        assertThat(result).bodyJson().extractingPath("$.failingTests[1].testCaseId").asNumber().isEqualTo((int) t2);
        assertThat(result).bodyJson().extractingPath("$.failingTests[1].projectName").isEqualTo("PayHub");

        // 30 gün = 30 nokta, son nokta bugün: 2 kalan (t1 testi ve senaryo)
        assertThat(result).bodyJson().extractingPath("$.daily.length()").isEqualTo(30);
        assertThat(result).bodyJson().extractingPath("$.daily[29].date").isEqualTo(LocalDate.now(ZONE).toString());
        assertThat(result).bodyJson().extractingPath("$.daily[29].failed").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.daily[29].passed").isEqualTo(0);
        assertThat(result).bodyJson().extractingPath("$.daily[0].passed").isEqualTo(0);
        assertThat(result).bodyJson().extractingPath("$.daily[0].avgResponseMs").isNull();

        assertThat(result).bodyJson().extractingPath("$.projects.length()").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.projects[0].name").isEqualTo("PayHub");
        assertThat(result).bodyJson().extractingPath("$.projects[0].runs").isEqualTo(5);
        assertThat(result).bodyJson().extractingPath("$.projects[1].runs").isEqualTo(0);

        assertThat(result).bodyJson().extractingPath("$.recentRuns.length()").isEqualTo(5);
        assertThat(result).bodyJson().extractingPath("$.recentRuns[0].kind").isEqualTo("TEST");
        assertThat(result).bodyJson().extractingPath("$.recentRuns[0].passed").isEqualTo(false);
    }

    @Test
    void projectFilterAndPeriodScopeEverything() {
        MvcTestResult titanOnly = mvc.get().uri("/api/dashboard?projectId={p}&days=30", titan.getId()).exchange();

        assertThat(titanOnly).bodyJson().extractingPath("$.summary.totalRuns").isEqualTo(0);
        assertThat(titanOnly).bodyJson().extractingPath("$.summary.successRate").isNull();
        assertThat(titanOnly).bodyJson().extractingPath("$.tests.total").isEqualTo(1);
        assertThat(titanOnly).bodyJson().extractingPath("$.tests.notRun").isEqualTo(1);
        assertThat(titanOnly).bodyJson().extractingPath("$.projects.length()").isEqualTo(1);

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
        runRecordRepository.save(new RunRecord(project, kind, targetId, "hedef", null, "DEV", startedAt, 10,
                passed, passed ? 1 : 0, 1, result));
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
