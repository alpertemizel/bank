package com.demir.testhub.testrun;

import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.environment.EnvironmentVariableService;
import com.demir.testhub.environment.ProjectEnvironment;
import com.demir.testhub.history.ActiveRun;
import com.demir.testhub.history.NewRun;
import com.demir.testhub.history.RunHistoryService;
import com.demir.testhub.history.RunKind;
import com.demir.testhub.history.RunLauncher;
import com.demir.testhub.history.RunOrigin;
import com.demir.testhub.history.RunOutcome;
import com.demir.testhub.history.RunStartedResponse;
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
 * İki yol (Faz 6a, bkz. RunLauncher): run() sonucu bekler, start() arka planda başlatıp numarayı döner. İkisi de
 * önce prepare() ile denetler (404/400/429 hemen döner), sonra aynı execute()'u çalıştırır.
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
    private final RunLauncher runLauncher;

    public TestRunService(TestCaseService testCaseService, EnvironmentService environmentService,
                          EnvironmentVariableService environmentVariableService, TestRunner testRunner,
                          RunHistoryService runHistoryService, RunLimiter runLimiter, RunLauncher runLauncher) {
        this.testCaseService = testCaseService;
        this.environmentService = environmentService;
        this.environmentVariableService = environmentVariableService;
        this.testRunner = testRunner;
        this.runHistoryService = runHistoryService;
        this.runLimiter = runLimiter;
        this.runLauncher = runLauncher;
    }

    /** Testi çalıştırır ve sonucunu döner. */
    public TestRunResponse run(Long projectId, Long testCaseId, TestRunRequest request, RunOrigin origin) {
        Prepared prepared = prepare(projectId, testCaseId, request, origin);
        return runLauncher.runAndWait(prepared.run(), prepared.permit(), "test", active -> execute(prepared, active));
    }

    /** Testi arka planda başlatır; sonucu GET /api/runs/{runId} ile izlenir. */
    public RunStartedResponse start(Long projectId, Long testCaseId, TestRunRequest request, RunOrigin origin) {
        Prepared prepared = prepare(projectId, testCaseId, request, origin);
        return runLauncher.runInBackground(prepared.run(), prepared.permit(), "test",
                active -> execute(prepared, active));
    }

    /** Denetimleri geçmiş, yeri alınmış, numarası ayrılmış bir çalıştırma: motora verilecek her şey. */
    private record Prepared(NewRun run, RunLimiter.Permit permit, TestCaseResponse testCase, Environment environment,
                            Map<Long, EnvironmentValues> environmentValues, Map<String, String> variables) {
    }

    private Prepared prepare(Long projectId, Long testCaseId, TestRunRequest request, RunOrigin origin) {
        TestCaseResponse testCase = testCaseService.findById(projectId, testCaseId);
        ProjectEnvironment selected = environmentService.getProjectEnvironment(projectId, request.environmentId());
        Environment environment = selected.environment();
        Variables.checkInput(request.variables());
        Map<Long, EnvironmentValues> environmentValues = environmentVariableService.valuesFor(
                Map.of(projectId, environment.getId()), InputVariables.environmentRefs(List.of(testCase)));
        // Anlık görüntü (V24): motora verilecek testin, ortamın ve değişkenlerin kendisinden; bkz. RunSnapshot.
        RunSnapshot snapshot = RunSnapshot.of(null, List.of(testCase), null, List.of(selected), environmentValues,
                request.variables());
        // Yer yoksa 429. Yer çalıştırma bitince (hata olsa bile) RunLauncher tarafından bırakılır.
        RunLimiter.Permit permit = runLimiter.acquire(projectId);
        try {
            long runId = runHistoryService.reserveId();
            NewRun run = NewRun.singleProject(runId, projectId, RunKind.TEST, testCase.id(), testCase.name(),
                    environment.getId(), environment.getName(), Instant.now(), 1, origin, snapshot);
            return new Prepared(run, permit, testCase, environment, environmentValues, request.variables());
        } catch (RuntimeException e) {
            permit.close();
            throw e;
        }
    }

    private RunLauncher.Finished<TestRunResponse> execute(Prepared prepared, ActiveRun active) {
        NewRun run = prepared.run();
        VariableContext context = VariableContext.start(prepared.variables(), prepared.environmentValues(),
                new RunInfo(run.id(), 1, run.startedAt()));
        TestRunResponse result = testRunner.run(prepared.testCase(), prepared.environment(), context, true,
                runLimiter.startDeadline(active.cancellation())).response();
        active.progress().advance();
        long durationMs = Duration.between(result.startedAt(), Instant.now()).toMillis();
        return new RunLauncher.Finished<>(result.withRunId(run.id()),
                new RunOutcome(durationMs, result.passed(), result.passed() ? 1 : 0, 1, result));
    }
}
