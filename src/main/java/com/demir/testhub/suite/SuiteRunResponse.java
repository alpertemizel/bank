package com.demir.testhub.suite;

import com.demir.testhub.testrun.TestRunResponse;

import java.time.Instant;
import java.util.List;

/**
 * Bir takım çalıştırmasının sonucu.
 *
 * Senaryodan farklı olarak SKIPPED yok: takımdaki her test her zaman çalışır.
 * Her testin sonucu tek test çalıştırmasıyla aynı yapıdadır (TestRunResponse); geçti/kaldı onun "passed" alanında.
 *
 * @param passed      tüm testler geçti
 * @param passedTests geçen test sayısı ("8/10 test başarılı" gibi gösterim için)
 * @param durationMs  tüm takımın süresi
 * @param results     testlerin sonuçları, takımdaki sırayla
 */
public record SuiteRunResponse(
        Long suiteId,
        String suiteName,
        Long environmentId,
        String environmentName,
        Instant startedAt,
        long durationMs,
        boolean passed,
        int passedTests,
        int totalTests,
        List<TestRunResponse> results
) {
}
