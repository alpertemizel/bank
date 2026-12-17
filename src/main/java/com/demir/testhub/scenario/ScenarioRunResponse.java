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
 * @param cleanupWarning   temizlik adımları (Faz 4c) tamamlanamadıysa uyarı ("test verisi kalmış olabilir"); yoksa
 *                         null. Temizlik senaryonun sonucunu (passed, passedSteps) değiştirmez; geçen ve toplam adım
 *                         sayıları yalnızca ana adımları sayar.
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
        String cleanupWarning,
        List<StepResult> steps,
        Long runId,
        DatasetRef dataset,
        Integer passedIterations,
        Integer totalIterations,
        List<IterationResult> iterations
) {

    /**
     * PASSED/FAILED: adım (iterasyon) çalıştı. SKIPPED: hiç çalıştırılmadı; adımda önceki bir adım kaldığı,
     * süre sınırı dolduğu ya da adımın koşulu sağlanmadığı için (message hangisi olduğunu söyler), iterasyonda süre
     * sınırı dolduğu için.
     *
     * Koşulu sağlanmadığı için atlanan adım senaryoyu KALDIRMAZ: "EFT değilse bu adımı atla" bilerek kurulmuş bir
     * daldır. Bu yüzden geçen adım sayısına (passedSteps) da girer; "3/3 adım" = hiçbir adım kalmadı.
     *
     * AMBIGUOUS (Faz 4a): veriyi değiştiren istek gönderildi ama yanıt gelmedi; işlemin yapılıp yapılmadığı bilinmiyor.
     * Kalan sayılır ve senaryo durur: sonraki adımlar bilinmeyen bir duruma dayanırdı. İterasyonda bir adım belirsizse
     * iterasyon da AMBIGUOUS olur.
     */
    public enum StepStatus { PASSED, FAILED, SKIPPED, AMBIGUOUS }

    /**
     * @param key        adımın anahtarı (V19); eski kayıtlarda (Faz 2 öncesi geçmiş) yok, null
     * @param type       adımın türü (V20); eski kayıtlarda null (hepsi test adımıydı)
     * @param phase      ana adım (MAIN) ya da temizlik adımı (CLEANUP, V23); eski kayıtlarda null (hepsi ana adımdı)
     * @param name       ekrandaki adı: verilen ad, testin adı ya da "Bekle" / "Değişken ata"; eski kayıtlarda null
     *                   (testCaseName kullanılır)
     * @param testCaseId test alanları (testCaseId … projectName) yalnızca test adımında dolu
     * @param condition  adımın koşulu ve değerleri yazılmış hali, maskeli ("{{data.tip}} == 'EFT' → FAST == 'EFT'");
     *                   koşulsuz adımda null
     * @param message    durumun açıklaması: "Koşul sağlanmadı", "2000 ms beklendi", hesap hatası...; yoksa null
     * @param durationMs bekleme, atama ve sorgula adımının (tüm sorguların) süresi; test adımında null (süre result
     *                   içinde)
     * @param variables  "değişken ata" adımının atadıkları, maskeli; diğer adımlarda null
     * @param result     adımın test sonucu (TestRunResponse ile aynı); sorgula adımında SON sorgunun sonucu. Adım
     *                   çalışmadıysa ve test çalıştırmayan türlerde null
     * @param poll       sorgula adımının sorguları (Faz 4b); diğer adımlarda ve eski kayıtlarda null
     */
    public record StepResult(int position, String key, StepType type, StepPhase phase, String name, Long testCaseId,
                             String testCaseName, Long projectId, String projectName, StepStatus status,
                             String condition, String message, Long durationMs, List<AssignedVariable> variables,
                             TestRunResponse result, PollSummary poll) {

        /** İstek/yanıt gövdeleri ve başlıkları atılmış, sorgu listesi kısaltılmış hali (bkz. IterationResult.detailed). */
        StepResult compact() {
            return new StepResult(position, key, type, phase, name, testCaseId, testCaseName, projectId, projectName, status,
                    condition, message, durationMs, variables, result == null ? null : result.compact(),
                    poll == null ? null : poll.compact());
        }
    }

    /**
     * Sorgula adımının özeti (Faz 4b). Yalnızca SON sorgunun yanıtı tam saklanır (StepResult.result); öncekilerden
     * kısa bir satır kalır. 5 dakikalık bir sorgulama 300 sorgu yapabilir; hepsi saklanmaz, son
     * StepPoller.MAX_SHOWN_POLLS tanesi tutulur.
     *
     * @param until     bitme koşulu (formül)
     * @param satisfied koşul sağlandı mı
     * @param count     yapılan sorgu sayısı (attempts'tekinden fazla olabilir)
     * @param attempts  son sorgular, sırasıyla
     */
    public record PollSummary(String until, boolean satisfied, int count, List<PollAttempt> attempts) {

        /** Ayrıntısız iterasyonlarda yalnızca son 3 sorgu. */
        PollSummary compact() {
            return attempts.size() <= 3 ? this
                    : new PollSummary(until, satisfied, count,
                    List.copyOf(attempts.subList(attempts.size() - 3, attempts.size())));
        }
    }

    /**
     * Sorgula adımında bir sorgu.
     *
     * @param number     1'den başlayan sorgu numarası
     * @param httpStatus yanıtın durum kodu; istek gönderilemediyse null
     * @param durationMs sorgunun süresi (istek ve koşul; sorgular arası bekleme hariç)
     * @param values     koşulun değerleri yazılmış hali, maskeli ("PENDING == 'COMPLETED'"); istek gönderilemediyse null
     * @param holds      koşul doğru çıktı
     * @param error      koşul hesaplanamadıysa ya da istek gönderilemediyse nedeni; yoksa null
     */
    public record PollAttempt(int number, Integer httpStatus, long durationMs, String values, boolean holds,
                              String error) {
    }

    /**
     * "Değişken ata" adımında bir atamanın sonucu.
     *
     * @param formula     yazılan formül
     * @param calculation formülün değerleri yazılmış hali ("1000.00 - 150"), maskeli
     * @param value       sonuç, maskeli (adı sır gibi olan değişkende "****"); hesaplanamadıysa null
     * @param error       hesaplanamadıysa nedeni; yoksa null
     */
    public record AssignedVariable(String name, String formula, String calculation, String value, String error) {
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
     * @param steps       ana adımlar, sonra temizlik adımları; passedSteps yalnızca ana adımları sayar
     * @param cleanupWarning bu iterasyonun temizliği tamamlanamadıysa uyarı; yoksa null
     */
    public record IterationResult(int index, Map<String, String> data, StepStatus status, int passedSteps,
                                  long durationMs, boolean detailed, List<StepResult> steps, String cleanupWarning) {
    }

    public ScenarioRunResponse withRunId(Long runId) {
        return new ScenarioRunResponse(scenarioId, scenarioName, environments, startedAt, durationMs, passed,
                passedSteps, totalSteps, stopReason, cleanupWarning, steps, runId, dataset, passedIterations, totalIterations,
                iterations);
    }
}
