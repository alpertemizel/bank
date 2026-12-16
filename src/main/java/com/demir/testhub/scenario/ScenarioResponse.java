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
     * @param position 1'den başlayan adım numarası (ekranda "1. adım" diye gösterilir)
     * @param key      adımın anahtarı (V19): sonraki adımlar bu adımın çektiklerini {{steps.key.x}} ile kullanır
     */
    public record Step(int position, String key, Long testCaseId, String testCaseName, String method, String path,
                       Long projectId, String projectName) {
    }
}
