package com.demir.testhub.scenario;

import com.demir.testhub.environment.EnvironmentChoice;
import com.demir.testhub.testrun.TestRunResponse;

import java.time.Instant;
import java.util.List;

/**
 * Bir senaryo çalıştırmasının sonucu.
 *
 * @param environments her proje için kullanılan ortam, adımlarda ilk geçtikleri sırayla
 * @param passed       tüm adımlar geçti
 * @param passedSteps  geçen adım sayısı ("7/7 adım başarılı" gibi gösterim için)
 * @param durationMs   tüm senaryonun süresi
 * @param stopReason   senaryo bir sınır yüzünden erken durduysa nedeni (ör. süre sınırı); yoksa null.
 *                     Bir adımın kalması burada yazılmaz, o adımın sonucunda görünür.
 * @param runId        geçmişteki kaydın numarası; geçmişe yazılan JSON'da null (bkz. SuiteRunResponse)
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
        Long runId
) {

    /** PASSED/FAILED: adım çalıştı. SKIPPED: önceki bir adım kaldığı için hiç çalıştırılmadı. */
    public enum StepStatus { PASSED, FAILED, SKIPPED }

    /**
     * @param result adımın test sonucu (TestRunResponse ile aynı); SKIPPED adımlarda null
     */
    public record StepResult(int position, Long testCaseId, String testCaseName, Long projectId, String projectName,
                             StepStatus status, TestRunResponse result) {
    }

    public ScenarioRunResponse withRunId(Long runId) {
        return new ScenarioRunResponse(scenarioId, scenarioName, environments, startedAt, durationMs, passed,
                passedSteps, totalSteps, stopReason, steps, runId);
    }
}
