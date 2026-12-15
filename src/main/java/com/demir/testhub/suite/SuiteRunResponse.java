package com.demir.testhub.suite;

import com.demir.testhub.environment.EnvironmentChoice;
import com.demir.testhub.testrun.TestRunResponse;

import java.time.Instant;
import java.util.List;

/**
 * Bir takım çalıştırmasının sonucu.
 *
 * Senaryodan farklı olarak SKIPPED yok: bir testin kalması diğerlerini durdurmaz. Tek istisna süre sınırı:
 * aşılırsa kalan testler çalışmaz, "results" takımdan kısa kalır ve stopReason nedenini söyler.
 * Her testin sonucu tek test çalıştırmasıyla aynı yapıdadır (TestRunResponse); geçti/kaldı onun "passed" alanında.
 *
 * @param environments her proje için kullanılan ortam
 * @param passed      tüm testler geçti
 * @param passedTests geçen test sayısı ("8/10 test başarılı" gibi gösterim için)
 * @param durationMs  tüm takımın süresi
 * @param totalTests  takımdaki test sayısı (çalışmayanlar dahil)
 * @param stopReason  takım bir sınır yüzünden erken durduysa nedeni; yoksa null
 * @param results     çalışan testlerin sonuçları, takımdaki sırayla
 * @param runId       geçmişteki kaydın numarası. Geçmişe yazılan JSON'da null (kayıt o an henüz yok),
 *                    çalıştırana dönen yanıtta dolu (bkz. withRunId).
 */
public record SuiteRunResponse(
        Long suiteId,
        String suiteName,
        List<EnvironmentChoice> environments,
        Instant startedAt,
        long durationMs,
        boolean passed,
        int passedTests,
        int totalTests,
        String stopReason,
        List<TestRunResponse> results,
        Long runId
) {

    /** Record'lar değiştirilemez; runId'li bir kopyasını döner. */
    public SuiteRunResponse withRunId(Long runId) {
        return new SuiteRunResponse(suiteId, suiteName, environments, startedAt, durationMs, passed,
                passedTests, totalTests, stopReason, results, runId);
    }
}
