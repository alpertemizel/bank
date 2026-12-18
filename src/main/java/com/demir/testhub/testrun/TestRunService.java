package com.demir.testhub.testrun;

import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.environment.EnvironmentVariableService;
import com.demir.testhub.environment.ProjectEnvironment;
import com.demir.testhub.history.NewRun;
import com.demir.testhub.history.RunHistoryService;
import com.demir.testhub.history.RunKind;
import com.demir.testhub.history.RunTrigger;
import com.demir.testhub.limits.RunLimiter;
import com.demir.testhub.testcase.InputVariables;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testcase.TestCaseService;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.variable.EnvironmentValues;
import com.demir.testhub.variable.RunInfo;
import com.demir.testhub.variable.VariableContext;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Tek bir testi çalıştırma: testi ve ortamı bulur (ikisi de bu projenin olmalı, değilse 404),
 * girilen değişkenleri denetler, motoru (TestRunner) çağırır, sonucu geçmişe yazar.
 *
 * Tek başına çalışan testte {{data.x}} ve {{steps.adim.x}} değerleri kullanıcıdan gelir (normalde veri setinden ve
 * önceki adımdan gelirdi). {{env.x}} / {{secret.x}} seçilen ortamda tanımlı olmalı (değilse 400).
 *
 * @Transactional değil (bkz. RequestExecutor): test ve ortam kendi kısa transaction'larında okunur.
 */
@Service
public class TestRunService {

    private final TestCaseService testCaseService;
    private final EnvironmentService environmentService;
    private final EnvironmentVariableService environmentVariableService;
    private final TestRunner testRunner;
    private final RunHistoryService runHistoryService;
    private final RunLimiter runLimiter;

    public TestRunService(TestCaseService testCaseService, EnvironmentService environmentService,
                          EnvironmentVariableService environmentVariableService, TestRunner testRunner,
                          RunHistoryService runHistoryService, RunLimiter runLimiter) {
        this.testCaseService = testCaseService;
        this.environmentService = environmentService;
        this.environmentVariableService = environmentVariableService;
        this.testRunner = testRunner;
        this.runHistoryService = runHistoryService;
        this.runLimiter = runLimiter;
    }

    public TestRunResponse run(Long projectId, Long testCaseId, TestRunRequest request) {
        TestCaseResponse testCase = testCaseService.findById(projectId, testCaseId);
        ProjectEnvironment selected = environmentService.getProjectEnvironment(projectId, request.environmentId());
        Environment environment = selected.environment();
        Variables.checkInput(request.variables());
        Map<Long, EnvironmentValues> environmentValues = environmentVariableService.valuesFor(
                Map.of(projectId, environment.getId()), InputVariables.environmentRefs(List.of(testCase)));
        // Anlık görüntü (V24): motora verilecek testin, ortamın ve değişkenlerin kendisinden; bkz. RunSnapshot.
        RunSnapshot snapshot = RunSnapshot.of(null, List.of(testCase), null, List.of(selected), environmentValues,
                request.variables());
        TestRunResponse result;
        long runId;
        // Yer yoksa 429; varsa test bitince (hata fırlasa bile) yer kendiliğinden boşalır.
        try (RunLimiter.Permit permit = runLimiter.acquire(projectId)) {
            runId = runHistoryService.reserveId();
            VariableContext context = VariableContext.start(request.variables(), environmentValues,
                    new RunInfo(runId, 1, Instant.now()));
            result = testRunner.run(testCase, environment, context, true, runLimiter.startDeadline()).response();
        }

        long durationMs = Duration.between(result.startedAt(), Instant.now()).toMillis();
        runHistoryService.record(NewRun.singleProject(runId, projectId, RunKind.TEST, testCase.id(), testCase.name(),
                environment.getId(), environment.getName(), result.startedAt(), durationMs, result.passed(),
                result.passed() ? 1 : 0, 1, result, RunTrigger.MANUAL, snapshot));
        return result.withRunId(runId);
    }
}
