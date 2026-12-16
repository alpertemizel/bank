package com.demir.testhub.scenario;

import com.demir.testhub.dataset.DatasetRef;
import com.demir.testhub.environment.EnvironmentChoice;
import com.demir.testhub.testrun.TestRunResponse;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Bir senaryo çalıştırmasının sonucu.
 *
 * İki biçimi var:
 * - Veri seti yoksa: senaryo bir kez çalışır, adımlar "steps" içinde; "iterations" null.
 * - Veri seti varsa (V18): senaryo her satır için bir kez çalışır; her çalışma bir İTERASYON ve "iterations"
 *   içinde kendi adımlarıyla durur. "steps" boş liste. Bir iterasyonun kalması diğerlerini durdurmaz:
 *   satırlar birbirinden bağımsız girdiler (bir satırda "yetersiz bakiye", diğerinde "geçerli transfer").
 *
 * @param environments     her proje için kullanılan ortam, adımlarda ilk geçtikleri sırayla
 * @param passed           tüm adımlar (veri setinde: tüm iterasyonlar) geçti
 * @param passedSteps      geçen adım sayısı ("7/7 adım başarılı" gibi). Veri setinde tüm iterasyonların toplamı.
 * @param totalSteps       adım sayısı; veri setinde adım sayısı × satır sayısı
 * @param durationMs       tüm senaryonun süresi
 * @param stopReason       senaryo bir sınır yüzünden erken durduysa nedeni (ör. süre sınırı); yoksa null.
 *                         Bir adımın kalması burada yazılmaz, o adımın sonucunda görünür.
 * @param runId            geçmişteki kaydın numarası; geçmişe yazılan JSON'da null (bkz. SuiteRunResponse)
 * @param dataset          kullanılan veri seti; yoksa null
 * @param passedIterations geçen iterasyon sayısı; veri seti yoksa null
 * @param totalIterations  iterasyon sayısı (satır sayısı); veri seti yoksa null
 */
public record ScenarioRunResponse(
        Long scenarioId,
        String scenarioName,
        List<EnvironmentChoice> environments,
        Instant startedAt,
        long durationMs,
        boolean passed,
        int passedSteps,
        int totalSteps,
        String stopReason,
        List<StepResult> steps,
        Long runId,
        DatasetRef dataset,
        Integer passedIterations,
        Integer totalIterations,
        List<IterationResult> iterations
) {

    /**
     * PASSED/FAILED: adım (iterasyon) çalıştı. SKIPPED: hiç çalıştırılmadı; adımda önceki bir adım kaldığı ya da
     * süre sınırı dolduğu için, iterasyonda süre sınırı dolduğu için.
     */
    public enum StepStatus { PASSED, FAILED, SKIPPED }

    /**
     * @param key    adımın anahtarı (V19); eski kayıtlarda (Faz 2 öncesi geçmiş) yok, null
     * @param result adımın test sonucu (TestRunResponse ile aynı); SKIPPED adımlarda null
     */
    public record StepResult(int position, String key, Long testCaseId, String testCaseName, Long projectId,
                             String projectName, StepStatus status, TestRunResponse result) {

        /** İstek/yanıt gövdeleri ve başlıkları atılmış hali (bkz. IterationResult.detailed). */
        StepResult compact() {
            return result == null ? this : new StepResult(position, key, testCaseId, testCaseName, projectId,
                    projectName, status, result.compact());
        }
    }

    /**
     * Veri setinin bir satırıyla yapılan çalıştırma.
     *
     * @param index       1'den başlayan satır numarası
     * @param data        satırın değerleri (adımlarda {{data.sutun}}); sentetik test verisi, sır içermez
     * @param passedSteps bu iterasyonda geçen adım sayısı
     * @param detailed    false ise adımların istek/yanıt gövdeleri ve başlıkları saklanmadı (yalnızca durum, süre,
     *                    doğrulama ve çekilen değişken sonuçları var). 1000 satırlık bir çalıştırmanın her yanıtı
     *                    saklansa geçmiş tablosu şişerdi; ilk iterasyonlar ve kalanların ilkleri ayrıntılı tutulur
     *                    (bkz. ScenarioRunService).
     */
    public record IterationResult(int index, Map<String, String> data, StepStatus status, int passedSteps,
                                  long durationMs, boolean detailed, List<StepResult> steps) {
    }

    public ScenarioRunResponse withRunId(Long runId) {
        return new ScenarioRunResponse(scenarioId, scenarioName, environments, startedAt, durationMs, passed,
                passedSteps, totalSteps, stopReason, steps, runId, dataset, passedIterations, totalIterations,
                iterations);
    }
}
