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
        Previous previous,
        List<DayPoint> daily,
        List<TargetStatus> targets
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

    /**
     * Bir önceki, aynı uzunluktaki dönem (ör. son 7 gün için ondan önceki 7 gün). Ekran kutucuklarda "▲3" gibi
     * değişimi gösterir: sayı tek başına iyi mi kötü mü söylemez, önceki dönemle karşılaştırınca anlam kazanır.
     */
    public record Previous(long totalRuns, Double successRate, Long p95ResponseMs, int failingTests) {
    }

    /**
     * Bir senaryonun ya da test setinin durumu: dashboard'daki ana tablonun bir satırı.
     *
     * @param kind        SCENARIO ya da SUITE
     * @param lastPassed  son çalıştırmanın sonucu; hiç çalışmadıysa null (last* alanları da null)
     * @param lastScheduled son çalıştırmayı zamanlayıcı mı başlattı
     * @param runs        dönemdeki çalıştırma sayısı; passedRuns: bunların kaçı geçti
     * @param recent      son 10 çalıştırmanın sonucu, eskiden yeniye (dönemden bağımsız). Kararsız (bazen geçip
     *                    bazen kalan, "flaky") senaryolar burada hemen görünür.
     */
    public record TargetStatus(RunKind kind, Long id, String name, Long lastRunId, Instant lastRunAt,
                               Boolean lastPassed, Integer lastPassedCount, Integer lastTotalCount,
                               boolean lastScheduled, long runs, long passedRuns, List<Boolean> recent) {
    }
}
