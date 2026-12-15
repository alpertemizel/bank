package com.demir.testhub.history;

import com.demir.testhub.environment.ProjectEnvironment;

import java.time.Instant;
import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Geçmişe yazılacak bir çalıştırma. Çalıştırma servisleri (TestRunService, ScenarioRunService,
 * SuiteRunService) bunu doldurup RunHistoryService.record'a verir.
 *
 * history paketi test/senaryo/takım paketlerini tanımaz (bağımlılık tek yönlü: onlar history'yi kullanır).
 * Bu yüzden sonuç "Object": hangi türde olursa olsun JSON'a çevrilip saklanır.
 *
 * @param projectId   yalnızca tek test çalıştırmasında dolu: testin projesi (proje silinince kayıt da silinir).
 *                    Senaryo/takımda null; çalıştırma birden çok projeye dokunabilir.
 * @param projectIds  çalıştırmanın dokunduğu projeler (geçmiş ve dashboard proje filtresi bunu kullanır)
 * @param passedCount geçen test/adım sayısı (tek testte 0 ya da 1)
 * @param result      ekrana dönen sonuç nesnesi; ZATEN MASKELİ olmalı
 * @param trigger     çalıştırmayı kim başlattı (kullanıcı ya da zamanlayıcı)
 */
public record NewRun(
        Long projectId,
        Set<Long> projectIds,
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

    /** Tek projeli çalıştırma (tek test). */
    public static NewRun singleProject(Long projectId, RunKind kind, Long targetId, String targetName,
                                       Long environmentId, String environmentName, Instant startedAt,
                                       long durationMs, boolean passed, int passedCount, int totalCount,
                                       Object result, RunTrigger trigger) {
        return new NewRun(projectId, Set.of(projectId), kind, targetId, targetName, environmentId, environmentName,
                startedAt, durationMs, passed, passedCount, totalCount, result, trigger);
    }

    /**
     * Senaryo/takım: her proje kendi ortamında. Tek ortam kullanıldıysa environmentId dolu;
     * birden çok ortamda null ve environmentName "Auth: DEV, PayHub: TEST" gibi bir özet.
     */
    public static NewRun multiProject(RunKind kind, Long targetId, String targetName,
                                      Collection<ProjectEnvironment> environments, Instant startedAt,
                                      long durationMs, boolean passed, int passedCount, int totalCount,
                                      Object result, RunTrigger trigger) {
        Set<Long> projectIds = environments.stream().map(ProjectEnvironment::projectId)
                .collect(Collectors.toUnmodifiableSet());
        Long environmentId = environments.size() == 1 ? environments.iterator().next().environmentId() : null;
        return new NewRun(null, projectIds, kind, targetId, targetName, environmentId,
                ProjectEnvironment.summary(environments), startedAt, durationMs, passed, passedCount, totalCount,
                result, trigger);
    }
}
