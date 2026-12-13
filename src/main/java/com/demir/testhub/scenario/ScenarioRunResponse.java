package com.demir.testhub.scenario;

import com.demir.testhub.testrun.TestRunResponse;

import java.time.Instant;
import java.util.List;

/**
 * Bir senaryo çalıştırmasının sonucu.
 *
 * @param passed      tüm adımlar geçti
 * @param passedSteps geçen adım sayısı ("7/7 adım başarılı" gibi gösterim için)
 * @param durationMs  tüm senaryonun süresi
 */
public record ScenarioRunResponse(
        Long scenarioId,
        String scenarioName,
        Long environmentId,
        String environmentName,
        Instant startedAt,
        long durationMs,
        boolean passed,
        int passedSteps,
        int totalSteps,
        List<StepResult> steps
) {

    /** PASSED/FAILED: adım çalıştı. SKIPPED: önceki bir adım kaldığı için hiç çalıştırılmadı. */
    public enum StepStatus { PASSED, FAILED, SKIPPED }

    /**
     * @param result adımın test sonucu (TestRunResponse ile aynı); SKIPPED adımlarda null
     */
    public record StepResult(int position, Long testCaseId, String testCaseName, StepStatus status,
                             TestRunResponse result) {
    }
}
