package com.demir.testhub.testrun;

import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.history.NewRun;
import com.demir.testhub.history.RunHistoryService;
import com.demir.testhub.history.RunKind;
import com.demir.testhub.history.RunTrigger;
import com.demir.testhub.limits.RunLimiter;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testcase.TestCaseService;
import com.demir.testhub.testcase.Variables;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

/**
 * Tek bir testi çalıştırma: testi ve ortamı bulur (ikisi de bu projenin olmalı, değilse 404),
 * girilen değişkenleri denetler, motoru (TestRunner) çağırır, sonucu geçmişe yazar.
 *
 * @Transactional değil (bkz. RequestExecutor): test ve ortam kendi kısa transaction'larında okunur.
 */
@Service
public class TestRunService {

    private final TestCaseService testCaseService;
    private final EnvironmentService environmentService;
    private final TestRunner testRunner;
    private final RunHistoryService runHistoryService;
    private final RunLimiter runLimiter;

    public TestRunService(TestCaseService testCaseService, EnvironmentService environmentService,
                          TestRunner testRunner, RunHistoryService runHistoryService, RunLimiter runLimiter) {
        this.testCaseService = testCaseService;
        this.environmentService = environmentService;
        this.testRunner = testRunner;
        this.runHistoryService = runHistoryService;
        this.runLimiter = runLimiter;
    }

    public TestRunResponse run(Long projectId, Long testCaseId, TestRunRequest request) {
        TestCaseResponse testCase = testCaseService.findById(projectId, testCaseId);
        Environment environment = environmentService.getEnvironment(projectId, request.environmentId());
        Variables.checkInput(request.variables());
        TestRunResponse result;
        // Yer yoksa 429; varsa test bitince (hata fırlasa bile) yer kendiliğinden boşalır.
        try (RunLimiter.Permit permit = runLimiter.acquire(projectId)) {
            result = testRunner.run(testCase, environment, request.variables()).response();
        }

        long durationMs = Duration.between(result.startedAt(), Instant.now()).toMillis();
        Long runId = runHistoryService.record(NewRun.singleProject(projectId, RunKind.TEST, testCase.id(), testCase.name(),
                environment.getId(), environment.getName(), result.startedAt(), durationMs, result.passed(),
                result.passed() ? 1 : 0, 1, result, RunTrigger.MANUAL));
        return result.withRunId(runId);
    }
}
