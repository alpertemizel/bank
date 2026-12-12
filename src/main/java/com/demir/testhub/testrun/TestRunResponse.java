package com.demir.testhub.testrun;

import com.demir.testhub.execution.ExchangeView;

import java.time.Instant;
import java.util.List;

/**
 * Bir test çalıştırmasının sonucu.
 *
 * Testin başarısız olması bir HTTP hatası değildir: uç nokta 200 döner, sonuç "passed" alanındadır.
 *
 * @param passed   istek gönderildi, tüm doğrulamalar geçti ve tüm değişkenler çekilebildi
 * @param error    istek hiç gönderilemediyse nedeni (tanımsız değişken, izinsiz adres, bağlantı hatası...);
 *                 bu durumda exchange null, doğrulama listeleri boştur
 * @param exchange gönderilen istek ve alınan yanıt (maskeli)
 */
public record TestRunResponse(
        Long testCaseId,
        String testCaseName,
        Long environmentId,
        String environmentName,
        Instant startedAt,
        boolean passed,
        String error,
        ExchangeView exchange,
        List<AssertionResult> assertions,
        List<ExtractionResult> extractions
) {
}
