package com.demir.testhub.dashboard;

import com.demir.testhub.history.RunKind;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Dashboard'un tek seferde ihtiyaç duyduğu her şey. Ekran tek istek atar; tüm sayılar aynı dönemden
 * (from'dan bugüne) ve aynı proje filtresinden hesaplanır, böylece kutucuklar ve grafikler birbiriyle tutar.
 *
 * @param projectId null: tüm projeler
 * @param timeZone  günlere bölmede kullanılan saat dilimi (ör. Europe/Istanbul)
 */
public record DashboardResponse(
        Long projectId,
        int days,
        Instant from,
        String timeZone,
        Summary summary,
        TestStatus tests,
        List<DayPoint> daily,
        List<ProjectHealth> projects,
        List<FailingTest> failingTests,
        List<RecentRun> recentRuns
) {

    /**
     * Dönemdeki çalıştırmalar (test, senaryo, takım; her biri bir çalıştırma).
     *
     * @param successRate    geçen / toplam, 0–1 arası; hiç çalıştırma yoksa null
     * @param avgResponseMs  hedef API'nin ortalama yanıt süresi (tüm test istekleri, senaryo/takım adımları dahil)
     * @param p95ResponseMs  isteklerin %95'i bu sürenin altında kaldı ("95. yüzdelik"); yavaş uçları gösterir
     */
    public record Summary(long totalRuns, long passedRuns, long failedRuns, Double successRate,
                          Long avgResponseMs, Long p95ResponseMs) {
    }

    /**
     * Testlerin dönemdeki SON sonucuna göre durumu. Test tek başına, bir senaryo adımı ya da bir takımın
     * parçası olarak çalışmış olabilir; hangisi en son olduysa o sayılır.
     *
     * @param notRun dönem içinde hiç çalışmamış testler
     */
    public record TestStatus(int total, int passing, int failing, int notRun) {
    }

    /** Bir gün. Çalıştırma olmayan günler de 0 ile listede yer alır (grafikte boşluk değil, sıfır görünsün). */
    public record DayPoint(LocalDate date, long passed, long failed, Long avgResponseMs, Long p95ResponseMs) {
    }

    /** Bir projenin (uygulamanın: PayHub, Titan...) dönemdeki çalıştırmaları. */
    public record ProjectHealth(Long projectId, String name, long runs, long passed, long failed) {
    }

    /** Dönemdeki son sonucu "kaldı" olan test. runId: o sonucun geçmiş kaydı (test, senaryo ya da takım). */
    public record FailingTest(Long projectId, String projectName, Long testCaseId, String name,
                              String environmentName, Instant lastRunAt, Long runId) {
    }

    public record RecentRun(Long id, Long projectId, String projectName, RunKind kind, String targetName,
                            String environmentName, Instant startedAt, long durationMs, boolean passed,
                            int passedCount, int totalCount) {
    }
}
