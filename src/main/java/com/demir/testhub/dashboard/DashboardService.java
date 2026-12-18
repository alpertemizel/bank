package com.demir.testhub.dashboard;

import com.demir.testhub.access.AccessService;
import com.demir.testhub.access.Permission;
import com.demir.testhub.access.ProjectScope;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.dashboard.DashboardResponse.DayPoint;
import com.demir.testhub.dashboard.DashboardResponse.Previous;
import com.demir.testhub.dashboard.DashboardResponse.Summary;
import com.demir.testhub.dashboard.DashboardResponse.TargetStatus;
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
import java.util.LinkedHashMap;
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
 * Test sonuçları dört yerde durur: tek test çalıştırması (kind=TEST), takım sonucundaki "results" dizisi
 * ve senaryo sonucundaki "steps[].result" ile "iterations[].steps[].result" (veri setli senaryo). TEST_RESULTS CTE'si
 * hepsini tek bir tabloya açar; böylece
 * "bu testin son durumu" ve "yanıt süreleri" nasıl çalıştırıldığından bağımsız hesaplanır.
 */
@Service
@Transactional(readOnly = true)
public class DashboardService {

    public static final int DEFAULT_DAYS = 30;
    public static final int MAX_DAYS = 365;
    /** Senaryo/set satırındaki "son 10" noktası. */
    private static final int RECENT_LIMIT = 10;

    // CTE ("WITH ... AS"): sorgunun içinde adı olan geçici bir tablo. Sonraki sorgular bunu kendi tablosu
    // gibi kullanır. :projectId null ise filtre yok (tüm projeler). Proje filtresi run_record_project'e bakar:
    // çok projeli bir senaryo (V14) dokunduğu her projenin dashboard'unda sayılır.
    //
    // Yalnızca TAMAMLANAN çalıştırmalar sayılır (V25, Faz 6a): süren çalıştırmanın henüz sonucu yok; iptal edilen ya
    // da yarıda kalan bir çalıştırma ise bir "geçti/kaldı" kararı değil, sayılsa başarı oranını haksız yere düşürürdü.
    //
    // Yalnızca kalan testlerin tekrarı (partial, V27) çalıştırma sayılarına ve setin son durumuna girmez (aşağıdaki
    // "NOT partial"lar): 2 testin geçmesi 50 testlik setin geçtiği anlamına gelmez. Testlerin kendi sonuçlarına
    // (TEST_RESULTS) girer; düzelen test dashboard'da "geçiyor" görünür.
    //
    // Yetki: "visible" sütunu, kullanıcının çalıştırmanın dokunduğu API'lerin HEPSİNİ görüp göremediği. Çalıştırma
    // sayılarına yalnızca bunlar girer (geçmiş listesiyle aynı kural). Testlerin kendi sonuçları ise test hangi
    // API'ninse ona göre süzülür: PayHub'ı gören, PayHub testinin çok API'li bir senaryodaki sonucunu da görür.
    private static final String RUNS = """
            runs AS (
                SELECT r.*, (:all OR (EXISTS (SELECT 1 FROM run_record_project rp WHERE rp.run_id = r.id)
                                      AND NOT EXISTS (SELECT 1 FROM run_record_project rp
                                                      WHERE rp.run_id = r.id AND rp.project_id NOT IN (:visible))))
                             AS visible
                FROM run_record r
                WHERE r.status = 'COMPLETED'
                  AND r.started_at >= :from AND r.started_at < :to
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
    //
    // Veri setli senaryoda (V18) adımlar "iterations[].steps[]" içinde; dördüncü kısım onları açar, her iterasyonun
    // her adımı ayrı bir test sonucu sayılır. Veri setsiz senaryoda "iterations" JSON null'dır ve
    // jsonb_array_elements null'a hata verir; CASE onu boş diziye ('[]') çevirir.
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
                UNION ALL
                SELECT r.id, COALESCE((s -> 'result' ->> 'projectId')::bigint, r.project_id),
                       (s ->> 'testCaseId')::bigint,
                       COALESCE(s -> 'result' ->> 'environmentName', r.environment_name),
                       r.started_at, (s -> 'result' ->> 'passed')::boolean,
                       (s -> 'result' -> 'exchange' ->> 'durationMs')::bigint
                FROM runs r
                     CROSS JOIN LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(r.result -> 'iterations') = 'array'
                                                                  THEN r.result -> 'iterations' ELSE '[]'::jsonb END) i
                     CROSS JOIN LATERAL jsonb_array_elements(i -> 'steps') s
                WHERE r.kind = 'SCENARIO' AND jsonb_typeof(s -> 'result') = 'object'
            ), test_results AS (
                SELECT * FROM all_test_results
                WHERE (:projectId IS NULL OR project_id = :projectId) AND (:all OR project_id IN (:visible))
            )
            """;

    private final JdbcClient jdbc;
    private final ProjectRepository projectRepository;
    private final AccessService accessService;

    public DashboardService(JdbcClient jdbc, ProjectRepository projectRepository, AccessService accessService) {
        this.jdbc = jdbc;
        this.projectRepository = projectRepository;
        this.accessService = accessService;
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
        if (projectId != null) {
            accessService.require(List.of(projectId), Permission.VIEW);
        }
        ProjectScope visible = accessService.visibleProjects();
        // Dönem, bugün dahil son "days" gün: 7 gün = bugün ve önceki 6 gün, gece yarısından başlayarak.
        LocalDate today = LocalDate.now(zone);
        LocalDate firstDay = today.minusDays(days - 1L);
        Instant from = firstDay.atStartOfDay(zone).toInstant();
        Instant to = today.plusDays(1).atStartOfDay(zone).toInstant();
        Params params = new Params(projectId, visible, utc(from), utc(to), zone.getId());
        // Önceki dönem: aynı uzunlukta, bu dönemin hemen öncesi (son 7 gün → ondan önceki 7 gün).
        Instant previousFrom = firstDay.minusDays(days).atStartOfDay(zone).toInstant();
        Params previousParams = new Params(projectId, visible, utc(previousFrom), utc(from), zone.getId());

        return new DashboardResponse(projectId, days, from, zone.getId(), summary(params), testStatus(params),
                previous(previousParams), daily(params, firstDay, today), targets(params));
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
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

    /** Her sorgu aynı parametreleri kullanır. Dönem [from, to): from dahil, to hariç. */
    private record Params(Long projectId, ProjectScope visible, OffsetDateTime from, OffsetDateTime to, String zone) {

        JdbcClient.StatementSpec bind(JdbcClient.StatementSpec spec) {
            // Tür açıkça BIGINT: değer null olunca PostgreSQL "IS NULL" karşılaştırmasında türü bilemezdi.
            return bindProjects(spec).param("from", from).param("to", to);
        }

        JdbcClient.StatementSpec bindProjects(JdbcClient.StatementSpec spec) {
            return spec.param("projectId", projectId, Types.BIGINT)
                    .param("all", visible.all()).param("visible", visible.idsForQuery());
        }
    }

    private Previous previous(Params p) {
        Summary summary = summary(p);
        return new Previous(summary.totalRuns(), summary.successRate(), summary.p95ResponseMs(),
                testStatus(p).failing());
    }

    private Summary summary(Params p) {
        record Runs(long total, long passed) {
        }
        Runs runs = p.bind(jdbc.sql("WITH " + RUNS + """
                        SELECT count(*) AS total, count(*) FILTER (WHERE passed) AS passed
                        FROM runs WHERE NOT partial AND visible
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
                        FROM runs WHERE NOT partial AND visible GROUP BY day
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
     * Aynı çalıştırmada bir test birden çok kez koştuysa (senaryoda iki adım, veri setinde her iterasyon)
     * "passed ASC" kalan sonucu öne alır (false < true): bir satırda bile kaldıysa test kalmış sayılır.
     * Silinmiş testler test_case tablosuyla birleştirilince (JOIN) kendiliğinden elenir.
     */
    private TestStatus testStatus(Params p) {
        // passed: testin dönemdeki son sonucu; dönemde hiç çalışmadıysa null.
        List<Boolean> latest = p.bind(jdbc.sql("WITH " + TEST_RESULTS + """
                        , latest AS (
                            SELECT DISTINCT ON (test_case_id) test_case_id, passed
                            FROM test_results
                            ORDER BY test_case_id, started_at DESC, run_id DESC, passed ASC
                        )
                        SELECT l.passed
                        FROM test_case tc
                        LEFT JOIN latest l ON l.test_case_id = tc.id
                        WHERE (:projectId IS NULL OR tc.project_id = :projectId)
                          AND (:all OR tc.project_id IN (:visible))
                        """))
                .query((rs, n) -> (Boolean) rs.getObject("passed", Boolean.class))
                .list();
        int passing = (int) latest.stream().filter(Boolean.TRUE::equals).count();
        int failing = (int) latest.stream().filter(Boolean.FALSE::equals).count();
        return new TestStatus(latest.size(), passing, failing, latest.size() - passing - failing);
    }

    /**
     * Her senaryo ve test seti için tek satır: son sonucu, dönemdeki başarı sayısı ve son 10 sonucu.
     * Hiç çalışmamış olanlar da listelenir (LEFT JOIN), böylece ekran "bunu kimse çalıştırmadı" diyebilir.
     *
     * row_number() OVER (PARTITION BY ... ORDER BY ...): "pencere fonksiyonu". Satırları gruplamadan her gruba
     * (her senaryoya) kendi içinde 1, 2, 3... sıra numarası verir; en yeni çalıştırma 1. Sonra rn <= 10 ile
     * her senaryonun son 10 çalıştırması alınır.
     *
     * API filtresi verilirse yalnızca o API'nin en az bir testini içeren senaryolar/setler listelenir.
     */
    private List<TargetStatus> targets(Params p) {
        record Row(String kind, long id, String name, Long runId, Instant startedAt, Boolean passed,
                   Integer passedCount, Integer totalCount, boolean scheduled) {
        }
        List<Row> rows = p.bindProjects(jdbc.sql("""
                        WITH targets AS (
                            SELECT 'SCENARIO' AS kind, s.id, s.name FROM scenario s
                            WHERE (:projectId IS NULL OR EXISTS (
                                SELECT 1 FROM scenario_step st JOIN test_case tc ON tc.id = st.test_case_id
                                WHERE st.scenario_id = s.id AND tc.project_id = :projectId))
                              AND (:all OR NOT EXISTS (
                                SELECT 1 FROM scenario_step st JOIN test_case tc ON tc.id = st.test_case_id
                                WHERE st.scenario_id = s.id AND tc.project_id NOT IN (:visible)))
                            UNION ALL
                            SELECT 'SUITE', t.id, t.name FROM test_suite t
                            WHERE (:projectId IS NULL OR EXISTS (
                                SELECT 1 FROM test_suite_item i JOIN test_case tc ON tc.id = i.test_case_id
                                WHERE i.suite_id = t.id AND tc.project_id = :projectId))
                              AND (:all OR NOT EXISTS (
                                SELECT 1 FROM test_suite_item i JOIN test_case tc ON tc.id = i.test_case_id
                                WHERE i.suite_id = t.id AND tc.project_id NOT IN (:visible)))
                        ), recent AS (
                            SELECT r.kind, r.target_id, r.id, r.started_at, r.passed, r.passed_count, r.total_count,
                                   r.triggered_by,
                                   row_number() OVER (PARTITION BY r.kind, r.target_id
                                                      ORDER BY r.started_at DESC, r.id DESC) AS rn
                            FROM run_record r WHERE r.kind IN ('SCENARIO', 'SUITE') AND r.status = 'COMPLETED'
                              AND NOT r.partial
                              AND (:all OR NOT EXISTS (SELECT 1 FROM run_record_project rp
                                                       WHERE rp.run_id = r.id AND rp.project_id NOT IN (:visible)))
                        )
                        SELECT t.kind, t.id, t.name, r.id AS run_id, r.started_at, r.passed,
                               r.passed_count, r.total_count, r.triggered_by
                        FROM targets t
                        LEFT JOIN recent r ON r.kind = t.kind AND r.target_id = t.id AND r.rn <= :recentLimit
                        ORDER BY t.kind, t.id, r.rn
                        """))
                .param("recentLimit", RECENT_LIMIT)
                .query((rs, n) -> new Row(rs.getString("kind"), rs.getLong("id"), rs.getString("name"),
                        (Long) rs.getObject("run_id", Long.class), instant(rs, "started_at"),
                        (Boolean) rs.getObject("passed", Boolean.class),
                        (Integer) rs.getObject("passed_count", Integer.class),
                        (Integer) rs.getObject("total_count", Integer.class),
                        "SCHEDULE".equals(rs.getString("triggered_by"))))
                .list();

        // Dönemdeki çalıştırma sayıları; anahtar "SCENARIO:12".
        Map<String, long[]> period = new HashMap<>();
        p.bind(jdbc.sql("WITH " + RUNS + """
                        SELECT kind, target_id, count(*) AS runs, count(*) FILTER (WHERE passed) AS passed
                        FROM runs WHERE kind IN ('SCENARIO', 'SUITE') AND NOT partial AND visible
                        GROUP BY kind, target_id
                        """))
                .query(rs -> {
                    period.put(rs.getString("kind") + ":" + rs.getLong("target_id"),
                            new long[]{rs.getLong("runs"), rs.getLong("passed")});
                });

        // Satırlar senaryo senaryo, her birinde en yeni çalıştırma önce geliyor; LinkedHashMap sırayı korur.
        Map<String, List<Row>> byTarget = new LinkedHashMap<>();
        for (Row row : rows) {
            byTarget.computeIfAbsent(row.kind() + ":" + row.id(), k -> new ArrayList<>()).add(row);
        }
        List<TargetStatus> targets = new ArrayList<>();
        byTarget.forEach((key, group) -> {
            Row last = group.getFirst();
            long[] counts = period.getOrDefault(key, new long[]{0, 0});
            // Ekranda soldan sağa eskiden yeniye okunsun diye ters çevrilir.
            List<Boolean> recent = group.stream().filter(r -> r.runId() != null).map(Row::passed).toList().reversed();
            targets.add(new TargetStatus(RunKind.valueOf(last.kind()), last.id(), last.name(), last.runId(),
                    last.startedAt(), last.passed(), last.passedCount(), last.totalCount(), last.scheduled(),
                    counts[0], counts[1], recent));
        });
        // Önce kalanlar, sonra geçenler, en sonda hiç çalışmamışlar; her grupta en yeni üstte.
        targets.sort(Comparator.comparingInt(DashboardService::rank)
                .thenComparing(TargetStatus::lastRunAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(TargetStatus::name, String.CASE_INSENSITIVE_ORDER));
        return targets;
    }

    private static int rank(TargetStatus target) {
        if (target.lastPassed() == null) {
            return 2;
        }
        return target.lastPassed() ? 1 : 0;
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
