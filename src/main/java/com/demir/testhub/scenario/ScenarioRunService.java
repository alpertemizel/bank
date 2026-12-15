package com.demir.testhub.scenario;

import com.demir.testhub.environment.EnvironmentChoice;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.environment.ProjectEnvironment;
import com.demir.testhub.history.NewRun;
import com.demir.testhub.history.RunHistoryService;
import com.demir.testhub.history.RunKind;
import com.demir.testhub.history.RunTrigger;
import com.demir.testhub.limits.RunLimiter;
import com.demir.testhub.scenario.ScenarioRunResponse.StepResult;
import com.demir.testhub.scenario.ScenarioRunResponse.StepStatus;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.testrun.MultiProjectRunRequest;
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
 * Senaryo motoru: adımları sırayla çalıştırır. Her adım KENDİ projesinin seçilen ortamına gider
 * (1. adım Auth/DEV'e, 2. adım PayHub/TEST'e); adres ve kimlik bilgisi o ortamdan gelir.
 *
 * Değişkenler adımdan adıma, projeler arasında da taşınır: Auth servisinden çekilen accessToken, PayHub adımında
 * "Bearer {{accessToken}}" olarak kullanılabilir. Her adım bir öncekinin bıraktığı değişkenlerle başlar
 * (TestRunner.Outcome.variables). Adı token/şifre gibi olan değişkenler sonraki adımlarda da maskelenir.
 *
 * Bir adım kalırsa senaryo DURUR, kalan adımlar SKIPPED olur: adımlar birbirine bağımlı (ödeme oluşmadıysa
 * "ödemeyi onayla" anlamsız ve yanlış ödeme kimliğiyle istek atabilir). Birbirinden bağımsız testleri
 * toplu çalıştırmak takımın işi; orada bir testin kalması diğerlerini durdurmaz.
 *
 * Sınırlar (RunLimiter): senaryo dokunduğu her projede bir yer kaplar (doluysa 429). Senaryonun toplam süresi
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

    public ScenarioRunResponse run(Long scenarioId, MultiProjectRunRequest request) {
        return run(scenarioId, request, RunTrigger.MANUAL);
    }

    /** @param trigger elle (MANUAL) mi, zamanlayıcıdan (SCHEDULE) mı; geçmişte görünür. */
    public ScenarioRunResponse run(Long scenarioId, MultiProjectRunRequest request, RunTrigger trigger) {
        ScenarioService.Loaded loaded = scenarioService.load(scenarioId);
        Map<Long, ProjectEnvironment> environments =
                environmentService.resolveSelection(loaded.projectIds(), request.environments());
        Variables.checkInput(request.variables());
        Map<String, String> variables = loaded.startingVariables(request.variables(), "Eksik başlangıç değişkeni");

        Instant startedAt = Instant.now();
        List<StepResult> results = new ArrayList<>();
        boolean stopped = false;
        String stopReason = null;
        int passedSteps = 0;

        List<TestCaseResponse> steps = loaded.steps();
        try (RunLimiter.Permit permit = runLimiter.acquire(environments.keySet())) {
            RunLimiter.RunDeadline deadline = runLimiter.startDeadline();
            for (int i = 0; i < steps.size(); i++) {
                TestCaseResponse testCase = steps.get(i);
                ProjectEnvironment target = environments.get(testCase.projectId());
                int position = i + 1;
                // İlk adım her zaman çalışır; sonrakilerden önce süre sınırına bakılır.
                if (!stopped && i > 0 && deadline.isOver()) {
                    stopped = true;
                    stopReason = deadline.stopReason(steps.size() - i, "adım");
                }
                if (stopped) {
                    results.add(new StepResult(position, testCase.id(), testCase.name(), target.projectId(),
                            target.projectName(), StepStatus.SKIPPED, null));
                    continue;
                }
                TestRunner.Outcome outcome = testRunner.run(testCase, target.environment(), variables);
                // Bir sonraki adım, bu adımın girdileri + çektiği değişkenlerle başlar.
                variables = outcome.variables();
                boolean passed = outcome.response().passed();
                if (passed) {
                    passedSteps++;
                } else {
                    stopped = true;
                }
                results.add(new StepResult(position, testCase.id(), testCase.name(), target.projectId(),
                        target.projectName(), passed ? StepStatus.PASSED : StepStatus.FAILED, outcome.response()));
            }
        }

        boolean passed = passedSteps == steps.size();
        long durationMs = Duration.between(startedAt, Instant.now()).toMillis();
        ScenarioResponse scenario = loaded.scenario();
        String environmentSummary = ProjectEnvironment.summary(environments.values());
        log.info("Senaryo çalıştı: '{}' ortam={} -> {} ({}/{} adım, {} ms)", scenario.name(), environmentSummary,
                passed ? "GEÇTİ" : "KALDI", passedSteps, steps.size(), durationMs);
        ScenarioRunResponse response = new ScenarioRunResponse(scenario.id(), scenario.name(),
                EnvironmentChoice.from(environments.values()), startedAt, durationMs, passed, passedSteps,
                steps.size(), stopReason, results, null);
        Long runId = runHistoryService.record(NewRun.multiProject(RunKind.SCENARIO, scenario.id(), scenario.name(),
                environments.values(), startedAt, durationMs, passed, passedSteps, steps.size(), response,
                trigger));
        return response.withRunId(runId);
    }
}
