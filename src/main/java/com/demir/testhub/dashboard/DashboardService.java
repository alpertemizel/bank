package com.demir.testhub.dashboard;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.dashboard.DashboardResponse.DayPoint;
import com.demir.testhub.dashboard.DashboardResponse.FailingTest;
import com.demir.testhub.dashboard.DashboardResponse.ProjectHealth;
import com.demir.testhub.dashboard.DashboardResponse.RecentRun;
import com.demir.testhub.dashboard.DashboardResponse.Summary;
import com.demir.testhub.dashboard.DashboardResponse.TestStatus;
import com.demir.testhub.history.RunKind;
import com.demir.testhub.project.ProjectRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Dashboard sayıları: çalıştırma geçmişinden (run_record) toplu sorgularla hesaplanır.
 *
 * Neden JPA değil de SQL? Buradaki işler "say, grupla, ortalamasını al" türünden: COUNT ... FILTER,
 * GROUP BY gün, yüzdelik (percentile). Entity'leri tek tek belleğe çekip Java'da saymak hem yavaş hem
 * gereksiz; veritabanı bunu tek sorguda yapar. JdbcClient: Spring'in düz SQL çalıştırmak için sunduğu
 * sade API. Sonuç satırlarını record'lara biz çeviririz (RowMapper, aşağıdaki lambda'lar).
 *
 * Test sonuçları üç yerde durur: tek test çalıştırması (kind=TEST), takım sonucundaki "results" dizisi
 * ve senaryo sonucundaki "steps[].result". TEST_RESULTS CTE'si üçünü tek bir tabloya açar; böylece
 * "bu testin son durumu" ve "yanıt süreleri" nasıl çalıştırıldığından bağımsız hesaplanır.
 */
@Service
@Transactional(readOnly = true)
public class DashboardService {

    public static final int DEFAULT_DAYS = 30;
    public static final int MAX_DAYS = 365;
    private static final int FAILING_LIMIT = 20;
    private static final int RECENT_LIMIT = 10;

    // CTE ("WITH ... AS"): sorgunun içinde adı olan geçici bir tablo. Sonraki sorgular bunu kendi tablosu
    // gibi kullanır. :projectId null ise filtre yok (tüm projeler). Proje filtresi run_record_project'e bakar:
    // çok projeli bir senaryo (V14) dokunduğu her projenin dashboard'unda sayılır.
    private static final String RUNS = """
            runs AS (
                SELECT r.* FROM run_record r
                WHERE r.started_at >= :from
                  AND (:projectId IS NULL OR EXISTS (
                        SELECT 1 FROM run_record_project rp WHERE rp.run_id = r.id AND rp.project_id = :projectId))
            )
            """;

    // jsonb_array_elements: JSON dizisinin her elemanını ayrı bir satır yapar. "->" JSON alanı (JSON olarak),
    // "->>" alanın metin hali. Senaryoda atlanan adımın result'ı JSON null'dır; jsonb_typeof ile eleniyor.
    //
    // Her test sonucunun projesi ve ortamı sonucun kendisinden okunur (V14: senaryo adımları farklı projelerde,
    // farklı ortamlarda çalışır). Eski kayıtlarda bu alanlar yok; COALESCE ile kaydın kendi değerine düşülür.
    // En sonda proje filtresi TEST SONUCUNA uygulanır: PayHub'ın dashboard'unda çok projeli senaryonun yalnızca
    // PayHub adımları sayılır.
    private static final String TEST_RESULTS = RUNS + """
            , all_test_results AS (
                SELECT r.id AS run_id, r.project_id, r.target_id AS test_case_id, r.environment_name,
                       r.started_at, r.passed,
                       (r.result -> 'exchange' ->> 'durationMs')::bigint AS response_ms
                FROM runs r WHERE r.kind = 'TEST'
                UNION ALL
                SELECT r.id, COALESCE((t ->> 'projectId')::bigint, r.project_id), (t ->> 'testCaseId')::bigint,
                       COALESCE(t ->> 'environmentName', r.environment_name),
                       r.started_at, (t ->> 'passed')::boolean,
                       (t -> 'exchange' ->> 'durationMs')::bigint
                FROM runs r CROSS JOIN LATERAL jsonb_array_elements(r.result -> 'results') t
                WHERE r.kind = 'SUITE'
                UNION ALL
                SELECT r.id, COALESCE((s -> 'result' ->> 'projectId')::bigint, r.project_id),
                       (s ->> 'testCaseId')::bigint,
                       COALESCE(s -> 'result' ->> 'environmentName', r.environment_name),
                       r.started_at, (s -> 'result' ->> 'passed')::boolean,
                       (s -> 'result' -> 'exchange' ->> 'durationMs')::bigint
                FROM runs r CROSS JOIN LATERAL jsonb_array_elements(r.result -> 'steps') s
                WHERE r.kind = 'SCENARIO' AND jsonb_typeof(s -> 'result') = 'object'
            ), test_results AS (
                SELECT * FROM all_test_results WHERE :projectId IS NULL OR project_id = :projectId
            )
            """;

    private final JdbcClient jdbc;
    private final ProjectRepository projectRepository;

    public DashboardService(JdbcClient jdbc, ProjectRepository projectRepository) {
        this.jdbc = jdbc;
        this.projectRepository = projectRepository;
    }

    /**
     * @param projectId null: tüm projeler
     * @param days      son kaç gün (bugün dahil), 1–365
     * @param timeZone  günlere bölmede kullanılacak saat dilimi; null ise sunucunun saat dilimi
     */
    public DashboardResponse get(Long projectId, int days, String timeZone) {
        if (days < 1 || days > MAX_DAYS) {
            throw new BadRequestException("Gün sayısı 1 ile " + MAX_DAYS + " arasında olmalı");
        }
        ZoneId zone = zone(timeZone);
        if (projectId != null && !projectRepository.existsById(projectId)) {
            throw new NotFoundException("API bulunamadı: " + projectId);
        }
        // Dönem, bugün dahil son "days" gün: 7 gün = bugün ve önceki 6 gün, gece yarısından başlayarak.
        LocalDate today = LocalDate.now(zone);
        LocalDate firstDay = today.minusDays(days - 1L);
        Instant from = firstDay.atStartOfDay(zone).toInstant();
        Params params = new Params(projectId, OffsetDateTime.ofInstant(from, ZoneOffset.UTC), zone.getId());

        TestStatusResult tests = testStatus(params);
        return new DashboardResponse(projectId, days, from, zone.getId(), summary(params), tests.status(),
                daily(params, firstDay, today), projects(params), tests.failing(), recentRuns(params));
    }

    private static ZoneId zone(String timeZone) {
        if (timeZone == null || timeZone.isBlank()) {
            return ZoneId.systemDefault();
        }
        try {
            return ZoneId.of(timeZone.trim());
        } catch (DateTimeException e) {
            throw new BadRequestException("Geçersiz saat dilimi: " + timeZone);
        }
    }

    /** Her sorgu aynı üç parametreyi kullanır. */
    private record Params(Long projectId, OffsetDateTime from, String zone) {

        JdbcClient.StatementSpec bind(JdbcClient.StatementSpec spec) {
            // Tür açıkça BIGINT: değer null olunca PostgreSQL "IS NULL" karşılaştırmasında türü bilemezdi.
            return spec.param("projectId", projectId, Types.BIGINT).param("from", from);
        }
    }

    private Summary summary(Params p) {
        record Runs(long total, long passed) {
        }
        Runs runs = p.bind(jdbc.sql("WITH " + RUNS + """
                        SELECT count(*) AS total, count(*) FILTER (WHERE passed) AS passed FROM runs
                        """))
                .query((rs, n) -> new Runs(rs.getLong("total"), rs.getLong("passed")))
                .single();
        // percentile_cont(0.95): değerleri sıralayıp %95'teki değeri verir (aradaki değeri hesaplayarak).
        long[] response = p.bind(jdbc.sql("WITH " + TEST_RESULTS + """
                        SELECT round(avg(response_ms)) AS avg_ms,
                               round(percentile_cont(0.95) WITHIN GROUP (ORDER BY response_ms)) AS p95_ms
                        FROM test_results
                        """))
                .query((rs, n) -> new long[]{nullableLong(rs, "avg_ms"), nullableLong(rs, "p95_ms")})
                .single();
        Double rate = runs.total() == 0 ? null : (double) runs.passed() / runs.total();
        return new Summary(runs.total(), runs.passed(), runs.total() - runs.passed(), rate,
                toNullable(response[0]), toNullable(response[1]));
    }

    private List<DayPoint> daily(Params p, LocalDate firstDay, LocalDate today) {
        // "started_at AT TIME ZONE 'Europe/Istanbul'": UTC'de saklanan anı o saat dilimindeki yerel saate çevirir;
        // ::date ile günü alırız. Böylece gece 01:00'deki bir çalıştırma (UTC'de önceki gün) doğru güne düşer.
        record Counts(long passed, long failed) {
        }
        Map<LocalDate, Counts> counts = new HashMap<>();
        p.bind(jdbc.sql("WITH " + RUNS + """
                        SELECT (started_at AT TIME ZONE :zone)::date AS day,
                               count(*) FILTER (WHERE passed) AS passed,
                               count(*) FILTER (WHERE NOT passed) AS failed
                        FROM runs GROUP BY day
                        """))
                .param("zone", p.zone())
                .query(rs -> {
                    counts.put(rs.getObject("day", LocalDate.class),
                            new Counts(rs.getLong("passed"), rs.getLong("failed")));
                });
        Map<LocalDate, long[]> times = new HashMap<>();
        p.bind(jdbc.sql("WITH " + TEST_RESULTS + """
                        SELECT (started_at AT TIME ZONE :zone)::date AS day,
                               round(avg(response_ms)) AS avg_ms,
                               round(percentile_cont(0.95) WITHIN GROUP (ORDER BY response_ms)) AS p95_ms
                        FROM test_results GROUP BY day
                        """))
                .param("zone", p.zone())
                .query(rs -> {
                    times.put(rs.getObject("day", LocalDate.class),
                            new long[]{nullableLong(rs, "avg_ms"), nullableLong(rs, "p95_ms")});
                });

        // Çalıştırma olmayan günleri de ekle: grafikte o gün "veri yok" değil "0 çalıştırma" görünsün.
        List<DayPoint> points = new ArrayList<>();
        for (LocalDate day = firstDay; !day.isAfter(today); day = day.plusDays(1)) {
            Counts c = counts.getOrDefault(day, new Counts(0, 0));
            long[] t = times.getOrDefault(day, new long[]{-1, -1});
            points.add(new DayPoint(day, c.passed(), c.failed(), toNullable(t[0]), toNullable(t[1])));
        }
        return points;
    }

    /**
     * Her testin dönemdeki son sonucu. "DISTINCT ON (test_case_id) ... ORDER BY test_case_id, started_at DESC":
     * PostgreSQL'e özgü; her test için sıralamadaki İLK satırı, yani en yeni sonucu bırakır.
     * Silinmiş testler test_case tablosuyla birleştirilince (JOIN) kendiliğinden elenir.
     */
    private TestStatusResult testStatus(Params p) {
        record Row(Long testCaseId, String name, Long projectId, String projectName, Long runId,
                   String environmentName, Instant lastRunAt, Boolean passed) {
        }
        List<Row> rows = p.bind(jdbc.sql("WITH " + TEST_RESULTS + """
                        , latest AS (
                            SELECT DISTINCT ON (test_case_id) test_case_id, run_id, environment_name, started_at, passed
                            FROM test_results
                            ORDER BY test_case_id, started_at DESC, run_id DESC
                        )
                        SELECT tc.id, tc.name, tc.project_id, pr.name AS project_name,
                               l.run_id, l.environment_name, l.started_at, l.passed
                        FROM test_case tc
                        JOIN project pr ON pr.id = tc.project_id
                        LEFT JOIN latest l ON l.test_case_id = tc.id
                        WHERE (:projectId IS NULL OR tc.project_id = :projectId)
                        """))
                .query((rs, n) -> new Row(rs.getLong("id"), rs.getString("name"), rs.getLong("project_id"),
                        rs.getString("project_name"), (Long) rs.getObject("run_id", Long.class),
                        rs.getString("environment_name"), instant(rs, "started_at"),
                        (Boolean) rs.getObject("passed", Boolean.class)))
                .list();

        int passing = 0;
        int notRun = 0;
        List<FailingTest> failing = new ArrayList<>();
        for (Row row : rows) {
            if (row.passed() == null) {
                notRun++;
            } else if (row.passed()) {
                passing++;
            } else {
                failing.add(new FailingTest(row.projectId(), row.projectName(), row.testCaseId(), row.name(),
                        row.environmentName(), row.lastRunAt(), row.runId()));
            }
        }
        TestStatus status = new TestStatus(rows.size(), passing, failing.size(), notRun);
        // En yeni kalan en üstte; ekranı boğmamak için ilk 20.
        List<FailingTest> shown = failing.stream()
                .sorted(Comparator.comparing(FailingTest::lastRunAt).reversed())
                .limit(FAILING_LIMIT)
                .toList();
        return new TestStatusResult(status, shown);
    }

    record TestStatusResult(TestStatus status, List<FailingTest> failing) {
    }

    /**
     * Proje başına dönemdeki çalıştırmalar. Hiç çalıştırması olmayan projeler de 0 ile listelenir (LEFT JOIN).
     * Çok projeli bir senaryo dokunduğu her projede bir kez sayılır.
     */
    private List<ProjectHealth> projects(Params p) {
        return p.bind(jdbc.sql("WITH " + RUNS + """
                        SELECT pr.id, pr.name, count(r.id) AS runs,
                               count(r.id) FILTER (WHERE r.passed) AS passed,
                               count(r.id) FILTER (WHERE NOT r.passed) AS failed
                        FROM project pr
                        LEFT JOIN run_record_project rp ON rp.project_id = pr.id
                        LEFT JOIN runs r ON r.id = rp.run_id
                        WHERE (:projectId IS NULL OR pr.id = :projectId)
                        GROUP BY pr.id, pr.name
                        ORDER BY pr.name
                        """))
                .query((rs, n) -> new ProjectHealth(rs.getLong("id"), rs.getString("name"), rs.getLong("runs"),
                        rs.getLong("passed"), rs.getLong("failed")))
                .list();
    }

    /**
     * Son çalıştırmalar. projectId yalnızca tek projeli çalıştırmada dolu (ekran o projeye bağlantı verir);
     * projectName dokunulan projelerin adları, virgülle: "Auth, PayHub". string_agg: satırları tek metinde birleştirir.
     */
    private List<RecentRun> recentRuns(Params p) {
        return p.bind(jdbc.sql("WITH " + RUNS + """
                        SELECT r.id,
                               CASE WHEN count(pr.id) = 1 THEN min(pr.id) END AS project_id,
                               string_agg(pr.name, ', ' ORDER BY pr.name) AS project_name,
                               r.kind, r.target_name, r.environment_name,
                               r.started_at, r.duration_ms, r.passed, r.passed_count, r.total_count
                        FROM runs r
                        LEFT JOIN run_record_project rp ON rp.run_id = r.id
                        LEFT JOIN project pr ON pr.id = rp.project_id
                        GROUP BY r.id, r.kind, r.target_name, r.environment_name, r.started_at, r.duration_ms,
                                 r.passed, r.passed_count, r.total_count
                        ORDER BY r.started_at DESC, r.id DESC
                        LIMIT :limit
                        """))
                .param("limit", RECENT_LIMIT)
                .query((rs, n) -> new RecentRun(rs.getLong("id"), (Long) rs.getObject("project_id", Long.class),
                        rs.getString("project_name"), RunKind.valueOf(rs.getString("kind")),
                        rs.getString("target_name"), rs.getString("environment_name"), instant(rs, "started_at"),
                        rs.getLong("duration_ms"), rs.getBoolean("passed"), rs.getInt("passed_count"),
                        rs.getInt("total_count")))
                .list();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    // Sütun NULL ise -1 (ilkel long null olamaz); toNullable ile geri null'a çevrilir.
    private static long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? -1 : value;
    }

    private static Long toNullable(long value) {
        return value < 0 ? null : value;
    }
}
