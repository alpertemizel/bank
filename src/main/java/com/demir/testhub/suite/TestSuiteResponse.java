package com.demir.testhub.suite;

import java.time.Instant;
import java.util.List;

/** API'nin dışarıya döndüğü takım görünümü. Testlerin adı, method'u ve path'i de var (ScenarioResponse gibi). */
public record TestSuiteResponse(
        Long id,
        Long projectId,
        String name,
        String description,
        List<Item> testCases,
        Instant createdAt,
        Instant updatedAt
) {

    /** @param position 1'den başlayan sıra numarası */
    public record Item(int position, Long testCaseId, String testCaseName, String method, String path) {
    }
}
