package com.demir.testhub.suite;

import com.demir.testhub.project.ProjectRef;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * API'nin dışarıya döndüğü takım görünümü. Testlerin adı, method'u, path'i ve projesi de var (ScenarioResponse gibi).
 *
 * @param projects         takımdaki projeler, testlerde ilk geçtikleri sırayla (her biri için bir ortam seçilir)
 * @param defaultVariables varsayılan başlangıç değişkenleri
 * @param inputVariables   çalıştırırken dışarıdan verilmesi gereken değişkenler: bir testte kullanılıp o testin
 *                         kendisinin çekmedikleri (testler bağımsız; bkz. InputVariables.ofSuite)
 */
public record TestSuiteResponse(
        Long id,
        String name,
        String description,
        List<ProjectRef> projects,
        List<Item> testCases,
        Map<String, String> defaultVariables,
        List<String> inputVariables,
        Instant createdAt,
        Instant updatedAt
) {

    /** @param position 1'den başlayan sıra numarası */
    public record Item(int position, Long testCaseId, String testCaseName, String method, String path,
                       Long projectId, String projectName) {
    }
}
