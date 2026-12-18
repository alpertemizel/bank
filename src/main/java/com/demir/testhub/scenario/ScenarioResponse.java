package com.demir.testhub.scenario;

import com.demir.testhub.dataset.DatasetRef;
import com.demir.testhub.project.ProjectRef;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * API'nin dışarıya döndüğü senaryo görünümü. Adımlarda testin adı, method'u, path'i ve projesi de var;
 * ekran her adım için ayrıca test sorgulamak zorunda kalmasın.
 *
 * @param projects         senaryodaki projeler, adımlarda ilk geçtikleri sırayla. Çalıştırma ekranı her biri için
 *                         bir ortam seçtirir.
 * @param defaultVariables varsayılan başlangıç değişkenleri
 * @param inputVariables   çalıştırırken dışarıdan verilmesi gereken değişkenler, adımlarda ilk geçtikleri sırayla:
 *                         adımlarda kullanılıp önceki adımlarca çekilmeyenler (bkz. InputVariables). Çalıştırma
 *                         ekranı bunlar için hazır satır açar; varsayılanı olmayan boş bırakılırsa çalıştırmaz.
 * @param dataset          bağlı veri seti (V18), yoksa null
 * @param dataColumns      adımların {{data.x}} ile kullandığı veri seti sütunları, ilk geçtikleri sırayla
 */
public record ScenarioResponse(
        Long id,
        String name,
        String description,
        List<ProjectRef> projects,
        List<Step> steps,
        Map<String, String> defaultVariables,
        List<String> inputVariables,
        DatasetRef dataset,
        List<String> dataColumns,
        Instant createdAt,
        Instant updatedAt
) {

    /**
     * Test alanları (testCaseId … projectName) yalnızca test çalıştıran adımda (REQUEST, POLL) dolu; delayMs yalnızca
     * DELAY'de, assignments yalnızca SET_VARIABLE'da, untilCondition/pollIntervalMs/pollTimeoutMs yalnızca POLL'da.
     *
     * @param position    1'den başlayan adım numarası (ekranda "1. adım" diye gösterilir)
     * @param key         adımın anahtarı (V19): sonraki adımlar bu adımın çıktılarını {{steps.key.x}} ile kullanır
     * @param type        adımın türü (V20)
     * @param phase       ana adım (MAIN) ya da temizlik adımı (CLEANUP, V23); temizlik adımları listenin sonunda
     * @param name        verilen görünen ad; verilmediyse null (ekran testin adını / türün adını gösterir)
     * @param displayName ekranda gösterilecek ad: verilen ad, yoksa testin adı ya da "Bekle" / "Değişken ata"
     * @param condition   koşul formülü; null: her zaman çalışır
     * @param outputs     sonraki adımlara verdiği değerlerin adları ({{steps.key.ad}}): test adımında httpStatus ve
     *                    yanıttan çektikleri, atama adımında atadıkları
     * @param inputs      test adımında girdi eşlemeleri (Faz 7); yoksa boş liste
     */
    public record Step(int position, String key, StepType type, StepPhase phase, String name, String displayName, String condition,
                       Long testCaseId, String testCaseName, String method, String path, Long projectId,
                       String projectName, Integer delayMs, List<Assignment> assignments, String untilCondition,
                       Integer pollIntervalMs, Integer pollTimeoutMs, List<String> outputs,
                       List<StepInput> inputs) {
    }
}
