package com.demir.testhub.history;

import java.time.Instant;

/**
 * Geçmişe yazılacak bir çalıştırma. Çalıştırma servisleri (TestRunService, ScenarioRunService,
 * SuiteRunService) bunu doldurup RunHistoryService.record'a verir.
 *
 * history paketi test/senaryo/takım paketlerini tanımaz (bağımlılık tek yönlü: onlar history'yi kullanır).
 * Bu yüzden sonuç "Object": hangi türde olursa olsun JSON'a çevrilip saklanır.
 *
 * @param passedCount geçen test/adım sayısı (tek testte 0 ya da 1)
 * @param result      ekrana dönen sonuç nesnesi; ZATEN MASKELİ olmalı
 * @param trigger     çalıştırmayı kim başlattı (kullanıcı ya da zamanlayıcı)
 */
public record NewRun(
        Long projectId,
        RunKind kind,
        Long targetId,
        String targetName,
        Long environmentId,
        String environmentName,
        Instant startedAt,
        long durationMs,
        boolean passed,
        int passedCount,
        int totalCount,
        Object result,
        RunTrigger trigger
) {
}
