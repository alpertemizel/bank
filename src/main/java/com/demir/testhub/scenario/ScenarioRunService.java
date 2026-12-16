package com.demir.testhub.scenario;

import com.demir.testhub.dataset.DatasetRows;
import com.demir.testhub.environment.EnvironmentChoice;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.environment.ProjectEnvironment;
import com.demir.testhub.history.NewRun;
import com.demir.testhub.history.RunHistoryService;
import com.demir.testhub.history.RunKind;
import com.demir.testhub.history.RunTrigger;
import com.demir.testhub.limits.RunLimiter;
import com.demir.testhub.scenario.ScenarioRunResponse.IterationResult;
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
import java.util.LinkedHashMap;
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
 * Veri seti (V18): senaryoya bir veri seti bağlıysa adımlar her satır için baştan sona bir kez çalışır.
 * Her çalışma bir İTERASYON:
 * - Kendi değişkenleriyle başlar: başlangıç değişkenleri + satırın değerleri ({{data.amount}}). Bir iterasyonda
 *   çekilen token ya da ödeme kimliği sonraki iterasyona GEÇMEZ; satırlar birbirini etkilemesin.
 * - Bir iterasyonun kalması diğerlerini durdurmaz (satırlar bağımsız girdiler). İterasyon içinde ise adımlar
 *   yine bağımlı: bir adım kalınca o iterasyonun kalan adımları atlanır.
 * - Regresyon kontrolü yapılmaz: her satırın yanıtı farklıdır (bkz. TestRunner.run).
 * - İterasyonlar sırayla çalışır; paralel çalıştırma sonraki bir adım.
 *
 * Sınırlar (RunLimiter): senaryo dokunduğu her projede bir yer kaplar (doluysa 429). Senaryonun toplam süresi
 * testhub.limits.max-run-duration'ı aşarsa kalan adımlar (veri setinde kalan iterasyonlar da) SKIPPED olur
 * ve stopReason nedenini söyler.
 *
 * @Transactional değil: dış istekler sürerken veritabanı bağlantısı tutulmasın (bkz. RequestExecutor).
 */
@Service
public class ScenarioRunService {

    private static final Logger log = LoggerFactory.getLogger(ScenarioRunService.class);

    /** İstek/yanıt ayrıntısı her zaman saklanan ilk iterasyon sayısı. */
    static final int DETAILED_ITERATIONS = 20;
    /** Bunlardan sonra ayrıntısı saklanan en fazla KALAN iterasyon sayısı (kalanlar en çok merak edilenler). */
    static final int DETAILED_FAILURES = 20;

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
        // Eksik değişken ve veri setinin hazır olup olmadığı (sütunlar, en az bir satır) burada denetlenir.
        Map<String, String> variables = loaded.startingVariables(request.variables(), "Eksik başlangıç değişkeni");

        Instant startedAt = Instant.now();
        List<TestCaseResponse> steps = loaded.steps();
        DatasetRows dataset = loaded.dataset();
        Summary summary;
        try (RunLimiter.Permit permit = runLimiter.acquire(environments.keySet())) {
            RunLimiter.RunDeadline deadline = runLimiter.startDeadline();
            summary = dataset == null
                    ? runOnce(steps, environments, variables, deadline)
                    : runIterations(steps, environments, variables, dataset, deadline);
        }

        long durationMs = Duration.between(startedAt, Instant.now()).toMillis();
        ScenarioResponse scenario = loaded.scenario();
        String environmentSummary = ProjectEnvironment.summary(environments.values());
        if (dataset == null) {
            log.info("Senaryo çalıştı: '{}' ortam={} -> {} ({}/{} adım, {} ms)", scenario.name(), environmentSummary,
                    summary.passed() ? "GEÇTİ" : "KALDI", summary.passedSteps(), summary.totalSteps(), durationMs);
        } else {
            log.info("Senaryo çalıştı: '{}' veri seti='{}' ortam={} -> {} ({}/{} iterasyon, {} ms)", scenario.name(),
                    dataset.name(), environmentSummary, summary.passed() ? "GEÇTİ" : "KALDI",
                    summary.passedIterations(), summary.totalIterations(), durationMs);
        }
        ScenarioRunResponse response = new ScenarioRunResponse(scenario.id(), scenario.name(),
                EnvironmentChoice.from(environments.values()), startedAt, durationMs, summary.passed(),
                summary.passedSteps(), summary.totalSteps(), summary.stopReason(), summary.steps(), null,
                dataset == null ? null : dataset.ref(), summary.passedIterations(), summary.totalIterations(),
                summary.iterations());
        // Geçmiş listesindeki "8/10": veri setinde iterasyon, yoksa adım sayısı.
        int passedCount = dataset == null ? summary.passedSteps() : summary.passedIterations();
        int totalCount = dataset == null ? summary.totalSteps() : summary.totalIterations();
        Long runId = runHistoryService.record(NewRun.multiProject(RunKind.SCENARIO, scenario.id(), scenario.name(),
                environments.values(), startedAt, durationMs, summary.passed(), passedCount, totalCount, response,
                trigger));
        return response.withRunId(runId);
    }

    /** Çalıştırmanın sonucu; yanıt bundan kurulur. Veri seti yoksa iterasyon alanları null. */
    private record Summary(boolean passed, int passedSteps, int totalSteps, String stopReason, List<StepResult> steps,
                           Integer passedIterations, Integer totalIterations, List<IterationResult> iterations) {
    }

    /** Veri seti yok: adımlar bir kez çalışır. */
    private Summary runOnce(List<TestCaseResponse> steps, Map<Long, ProjectEnvironment> environments,
                            Map<String, String> variables, RunLimiter.RunDeadline deadline) {
        StepsOutcome outcome = runSteps(steps, environments, variables, deadline, true);
        return new Summary(outcome.passedSteps() == steps.size(), outcome.passedSteps(), steps.size(),
                outcome.stopReason(), outcome.results(), null, null, null);
    }

    /** Veri seti var: adımlar her satır için bir kez (bir iterasyon) çalışır. */
    private Summary runIterations(List<TestCaseResponse> steps, Map<Long, ProjectEnvironment> environments,
                                  Map<String, String> variables, DatasetRows dataset,
                                  RunLimiter.RunDeadline deadline) {
        List<Map<String, String>> rows = dataset.rows();
        List<IterationResult> iterations = new ArrayList<>();
        int passedIterations = 0;
        int passedSteps = 0;
        int detailedFailures = 0;
        String stopReason = null;

        for (int r = 0; r < rows.size(); r++) {
            Map<String, String> row = rows.get(r);
            int index = r + 1;
            // İlk iterasyon her zaman başlar; sonrakilerden önce süre sınırına bakılır.
            if (stopReason == null && r > 0 && deadline.isOver()) {
                stopReason = deadline.stopReason(rows.size() - r, "iterasyon");
            }
            if (stopReason != null) {
                iterations.add(new IterationResult(index, row, StepStatus.SKIPPED, 0, 0, true, List.of()));
                continue;
            }

            Instant iterationStart = Instant.now();
            StepsOutcome outcome = runSteps(steps, environments, withRow(variables, row), deadline, false);
            long iterationMs = Duration.between(iterationStart, Instant.now()).toMillis();
            boolean passed = outcome.passedSteps() == steps.size();
            if (passed) {
                passedIterations++;
            }
            passedSteps += outcome.passedSteps();
            if (outcome.stopReason() != null) {
                // Süre sınırı bu iterasyonun ortasında doldu: sonraki iterasyonlar da çalışmaz.
                int remaining = rows.size() - index;
                stopReason = remaining > 0 ? deadline.stopReason(remaining, "iterasyon") : outcome.stopReason();
            }

            // İlk 20 iterasyon ve sonrasında kalan ilk 20 iterasyon ayrıntılı; diğerlerinde istek/yanıt gövdesi yok.
            boolean detailed = index <= DETAILED_ITERATIONS;
            if (!detailed && !passed && detailedFailures < DETAILED_FAILURES) {
                detailed = true;
                detailedFailures++;
            }
            List<StepResult> results = detailed
                    ? outcome.results()
                    : outcome.results().stream().map(StepResult::compact).toList();
            iterations.add(new IterationResult(index, row, passed ? StepStatus.PASSED : StepStatus.FAILED,
                    outcome.passedSteps(), iterationMs, detailed, results));
        }

        return new Summary(passedIterations == rows.size(), passedSteps, steps.size() * rows.size(), stopReason,
                List.of(), passedIterations, rows.size(), iterations);
    }

    /** Adımların sonucu: her adımın sonucu, geçen adım sayısı ve (süre sınırı yüzünden durduysa) nedeni. */
    private record StepsOutcome(List<StepResult> results, int passedSteps, String stopReason) {
    }

    /**
     * Adımları sırayla çalıştırır. Bir adım kalınca ya da süre dolunca kalan adımlar SKIPPED olur.
     *
     * @param regressionCheck veri setli iterasyonlarda false (bkz. TestRunner.run)
     */
    private StepsOutcome runSteps(List<TestCaseResponse> steps, Map<Long, ProjectEnvironment> environments,
                                  Map<String, String> startVariables, RunLimiter.RunDeadline deadline,
                                  boolean regressionCheck) {
        Map<String, String> variables = startVariables;
        List<StepResult> results = new ArrayList<>();
        boolean stopped = false;
        String stopReason = null;
        int passedSteps = 0;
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
            TestRunner.Outcome outcome = testRunner.run(testCase, target.environment(), variables, regressionCheck);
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
        return new StepsOutcome(results, passedSteps, stopReason);
    }

    /** Başlangıç değişkenleri + satırın değerleri "data." ön ekiyle: amount → {{data.amount}}. */
    private static Map<String, String> withRow(Map<String, String> variables, Map<String, String> row) {
        Map<String, String> result = new LinkedHashMap<>(variables);
        row.forEach((column, value) -> result.put(Variables.DATA_PREFIX + column, value));
        return result;
    }
}
