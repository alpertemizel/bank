package com.demir.testhub.regression;

import java.time.Instant;
import java.util.List;

/**
 * Test sonucundaki "regression" alanı. Test case'te regresyon kontrolü kapalıysa sonuçta bu alan null'dır.
 *
 * @param baselineCapturedAt  karşılaştırılan referansın alındığı an (referans yoksa null)
 * @param baselineSourceRunId referansın alındığı çalıştırma kaydı (biliniyorsa)
 * @param differences         bulunan farklar, kırıcı olmayanlar (ADDED) dahil
 * @param truncated           fark sayısı sınırı aşıldı, liste kesildi
 */
public record RegressionResult(
        RegressionStatus status,
        String message,
        Instant baselineCapturedAt,
        Long baselineSourceRunId,
        List<Difference> differences,
        boolean truncated
) {

    public boolean failed() {
        return status == RegressionStatus.FAILED;
    }

    static RegressionResult notCompared(String message) {
        return new RegressionResult(RegressionStatus.NOT_COMPARED, message, null, null, List.of(), false);
    }
}
