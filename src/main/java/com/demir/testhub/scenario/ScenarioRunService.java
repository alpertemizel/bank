package com.demir.testhub.scenario;

import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.history.NewRun;
import com.demir.testhub.history.RunHistoryService;
import com.demir.testhub.history.RunKind;
import com.demir.testhub.history.RunTrigger;
import com.demir.testhub.limits.RunLimiter;
import com.demir.testhub.scenario.ScenarioRunResponse.StepResult;
import com.demir.testhub.scenario.ScenarioRunResponse.StepStatus;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.testrun.TestRunRequest;
import com.demir.testhub.testrun.TestRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Senaryo motoru: adımları sırayla, aynı ortamda çalıştırır.
 *
 * Değişkenler adımdan adıma taşınır: 1. adımın yanıtından çekilen accessToken, 2. adımda
 * "Bearer {{accessToken}}" olarak kullanılabilir. Her adım bir öncekinin bıraktığı değişkenlerle başlar
 * (TestRunner.Outcome.variables). Adı token/şifre gibi olan değişkenler sonraki adımlarda da maskelenir.
 *
 * Bir adım kalırsa senaryo DURUR, kalan adımlar SKIPPED olur: adımlar birbirine bağımlı (ödeme oluşmadıysa
 * "ödemeyi onayla" anlamsız ve yanlış ödeme kimliğiyle istek atabilir). Birbirinden bağımsız testleri
 * toplu çalıştırmak suite'in işi (sonraki adım); orada bir testin kalması diğerlerini durdurmaz.
 *
 * Sınırlar (RunLimiter): aynı anda çalışan senaryo sayısı sınırlıdır (doluysa 429). Senaryonun toplam süresi
 * testhub.limits.max-run-duration'ı aşarsa kalan adımlar da SKIPPED olur ve stopReason nedenini söyler.
 *
 * @Transactional değil: dış istekler sürerken veritabanı bağlantısı tutulmasın (bkz. RequestExecutor).
 */
@Service
public class ScenarioRunService {

    private static final Logger log = LoggerFactory.getLogger(ScenarioRunService.class);

    private final ScenarioService scenarioService;
    private final EnvironmentService environmentService;
    private final TestRunner testRunner;
    private final RunHistoryService runHistoryService;
    private final RunLimiter runLimiter;

    public ScenarioRunService(ScenarioService scenarioService, EnvironmentService environmentService,
                              TestRunner testRunner, RunHistoryService runHistoryService, RunLimiter runLimiter) {
        this.scenarioService = scenarioService;
        this.environmentService = environmentService;
        this.testRunner = testRunner;
        this.runHistoryService = runHistoryService;
        this.runLimiter = runLimiter;
    }

    public ScenarioRunResponse run(Long projectId, Long scenarioId, TestRunRequest request) {
        ScenarioService.Loaded loaded = scenarioService.load(projectId, scenarioId);
        Environment environment = environmentService.getEnvironment(projectId, request.environmentId());
        Variables.checkInput(request.variables());

        Instant startedAt = Instant.now();
        Map<String, String> variables = request.variables();
        List<StepResult> results = new ArrayList<>();
        boolean stopped = false;
        String stopReason = null;
        int passedSteps = 0;

        List<TestCaseResponse> steps = loaded.steps();
        try (RunLimiter.Permit permit = runLimiter.acquire(projectId)) {
            RunLimiter.RunDeadline deadline = runLimiter.startDeadline();
            for (int i = 0; i < steps.size(); i++) {
                TestCaseResponse testCase = steps.get(i);
                int position = i + 1;
                // İlk adım her zaman çalışır; sonrakilerden önce süre sınırına bakılır.
                if (!stopped && i > 0 && deadline.isOver()) {
                    stopped = true;
                    stopReason = deadline.stopReason(steps.size() - i, "adım");
                }
                if (stopped) {
                    results.add(new StepResult(position, testCase.id(), testCase.name(), StepStatus.SKIPPED, null));
                    continue;
                }
                TestRunner.Outcome outcome = testRunner.run(testCase, environment, variables);
                // Bir sonraki adım, bu adımın girdileri + çektiği değişkenlerle başlar.
                variables = outcome.variables();
                boolean passed = outcome.response().passed();
                if (passed) {
                    passedSteps++;
                } else {
                    stopped = true;
                }
                results.add(new StepResult(position, testCase.id(), testCase.name(),
                        passed ? StepStatus.PASSED : StepStatus.FAILED, outcome.response()));
            }
        }

        boolean passed = passedSteps == steps.size();
        long durationMs = Duration.between(startedAt, Instant.now()).toMillis();
        ScenarioResponse scenario = loaded.scenario();
        log.info("Senaryo çalıştı: '{}' ortam={} -> {} ({}/{} adım, {} ms)", scenario.name(), environment.getName(),
                passed ? "GEÇTİ" : "KALDI", passedSteps, steps.size(), durationMs);
        ScenarioRunResponse response = new ScenarioRunResponse(scenario.id(), scenario.name(), environment.getId(),
                environment.getName(), startedAt, durationMs, passed, passedSteps, steps.size(), stopReason, results);
        runHistoryService.record(new NewRun(projectId, RunKind.SCENARIO, scenario.id(), scenario.name(),
                environment.getId(), environment.getName(), startedAt, durationMs, passed, passedSteps, steps.size(),
                response, RunTrigger.MANUAL));
        return response;
    }
}
