package com.demir.testhub.scenario;

import java.time.Instant;
import java.util.List;

/**
 * API'nin dışarıya döndüğü senaryo görünümü. Adımlarda testin adı, method'u ve path'i de var;
 * ekran her adım için ayrıca test sorgulamak zorunda kalmasın.
 */
public record ScenarioResponse(
        Long id,
        Long projectId,
        String name,
        String description,
        List<Step> steps,
        Instant createdAt,
        Instant updatedAt
) {

    /** @param position 1'den başlayan adım numarası (ekranda "1. adım" diye gösterilir) */
    public record Step(int position, Long testCaseId, String testCaseName, String method, String path) {
    }
}
