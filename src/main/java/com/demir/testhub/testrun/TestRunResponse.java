package com.demir.testhub.testrun;

import com.demir.testhub.execution.ExchangeView;
import com.demir.testhub.regression.RegressionResult;

import java.time.Instant;
import java.util.List;

/**
 * Bir test çalıştırmasının sonucu.
 *
 * Testin başarısız olması bir HTTP hatası değildir: uç nokta 200 döner, sonuç "passed" alanındadır.
 *
 * @param projectId testin projesi. Çok projeli senaryo/takım sonuçlarında her testin hangi servise ait olduğunu
 *                  gösterir; dashboard proje filtresi de bunu kullanır.
 * @param passed   istek gönderildi, tüm doğrulamalar geçti, tüm değişkenler çekilebildi ve (kontrol açıksa)
 *                 referans yanıttan kırıcı fark yok
 * @param error    istek hiç gönderilemediyse nedeni (tanımsız değişken, izinsiz adres, bağlantı hatası...);
 *                 bu durumda exchange null, doğrulama listeleri boştur
 * @param exchange gönderilen istek ve alınan yanıt (maskeli)
 */
public record TestRunResponse(
        Long testCaseId,
        Long projectId,
        String testCaseName,
        Long environmentId,
        String environmentName,
        Instant startedAt,
        boolean passed,
        String error,
        ExchangeView exchange,
        List<AssertionResult> assertions,
        List<ExtractionResult> extractions,
        // Regresyon kontrolünün sonucu; test case'te kapalıysa null (bkz. RegressionService)
        RegressionResult regression,
        // Bu çalıştırmanın geçmişteki kaydı (run_record). Yalnızca testin tek başına çalıştırılmasının API yanıtında
        // dolu; senaryo/takım adımlarında ve geçmişte saklanan JSON'da null (kayıt, sonuç oluştuktan sonra yazılır).
        Long runId
) {

    /**
     * İstek/yanıt gövdeleri ve başlıkları atılmış hali; durum kodu, süre, doğrulama ve çekilen değişken sonuçları
     * kalır. Veri setli senaryoda (V18) çok sayıda iterasyonun hepsini ayrıntılı saklamamak için.
     */
    public TestRunResponse compact() {
        return new TestRunResponse(testCaseId, projectId, testCaseName, environmentId, environmentName, startedAt,
                passed, error, exchange == null ? null : exchange.withoutContent(), assertions, extractions,
                regression, runId);
    }

    TestRunResponse withRunId(Long id) {
        return new TestRunResponse(testCaseId, projectId, testCaseName, environmentId, environmentName, startedAt, passed, error,
                exchange, assertions, extractions, regression, id);
    }
}
