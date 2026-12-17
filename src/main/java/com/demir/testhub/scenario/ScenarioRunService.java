package com.demir.testhub.scenario;

import com.demir.testhub.dataset.DatasetRows;
import com.demir.testhub.environment.EnvironmentChoice;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.environment.EnvironmentVariableService;
import com.demir.testhub.environment.ProjectEnvironment;
import com.demir.testhub.history.NewRun;
import com.demir.testhub.history.RunHistoryService;
import com.demir.testhub.history.RunKind;
import com.demir.testhub.history.RunTrigger;
import com.demir.testhub.limits.RunLimiter;
import com.demir.testhub.scenario.ScenarioRunResponse.IterationResult;
import com.demir.testhub.scenario.ScenarioRunResponse.StepResult;
import com.demir.testhub.scenario.ScenarioRunResponse.StepStatus;
import com.demir.testhub.scenario.ScenarioService.RunStep;
import com.demir.testhub.testcase.InputVariables;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.testrun.MultiProjectRunRequest;
import com.demir.testhub.testrun.TestRunResponse;
import com.demir.testhub.testrun.TestRunner;
import com.demir.testhub.variable.EnvironmentValues;
import com.demir.testhub.variable.RunInfo;
import com.demir.testhub.variable.VariableContext;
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
 * (1. adım Auth/DEV'e, 2. adım PayHub/TEST'e); adres, kimlik bilgisi ve {{env.x}}/{{secret.x}} o ortamdan gelir.
 *
 * Değişkenler adımdan adıma, projeler arasında da taşınır (VariableContext). Bir adımın yanıttan çektiği değer iki
 * yoldan kullanılabilir:
 * - {{steps.login.accessToken}}: "login" anahtarlı adımın çektiği; hangi adımdan geldiği açık (Faz 2, önerilen).
 * - {{accessToken}}: düz ad (eski yol); aynı adı çeken son adımın değeri.
 * Adı token/şifre gibi olan değişkenler ve ortamın gizli değerleri sonraki adımlarda da maskelenir.
 *
 * Adım türleri (V20, bkz. runSteps): test adımı, bekleme ve "değişken ata". Her adımın isteğe bağlı bir KOŞULU
 * olabilir; koşul yanlışsa adım atlanır ama senaryo sürer (bilerek kurulmuş bir dal: "EFT ise bu adımı çalıştır").
 *
 * Bir adım kalırsa senaryo DURUR, kalan adımlar SKIPPED olur: adımlar birbirine bağımlı (ödeme oluşmadıysa
 * "ödemeyi onayla" anlamsız ve yanlış ödeme kimliğiyle istek atabilir). Birbirinden bağımsız testleri
 * toplu çalıştırmak takımın işi; orada bir testin kalması diğerlerini durdurmaz.
 *
 * Veri seti (V18): senaryoya bir veri seti bağlıysa adımlar her satır için baştan sona bir kez çalışır.
 * Her çalışma bir İTERASYON:
 * - Kendi değişken bağlamıyla başlar: başlangıç değişkenlerinin kopyası + satırın değerleri ({{data.amount}},
 *   sütun türüyle). Bir iterasyonda çekilen token ya da ödeme kimliği sonraki iterasyona GEÇMEZ.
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
    private final EnvironmentVariableService environmentVariableService;
    private final TestRunner testRunner;
    private final RunHistoryService runHistoryService;
    private final RunLimiter runLimiter;

    public ScenarioRunService(ScenarioService scenarioService, EnvironmentService environmentService,
                              EnvironmentVariableService environmentVariableService, TestRunner testRunner,
                              RunHistoryService runHistoryService, RunLimiter runLimiter) {
        this.scenarioService = scenarioService;
        this.environmentService = environmentService;
        this.environmentVariableService = environmentVariableService;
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
        // Eksik değişken, veri setinin hazır olup olmadığı ve adım başvuruları burada denetlenir.
        Map<String, String> variables = loaded.startingVariables(request.variables(), "Eksik başlangıç değişkeni");
        // {{env.x}} / {{secret.x}} seçilen ortamlarda tanımlı olmalı; değilse burada 400.
        Map<Long, EnvironmentValues> environmentValues = environmentVariableService.valuesFor(environments.values(),
                InputVariables.environmentRefs(loaded.testCases()));

        Instant startedAt = Instant.now();
        List<RunStep> steps = loaded.steps();
        DatasetRows dataset = loaded.dataset();
        Summary summary;
        long runId;
        try (RunLimiter.Permit permit = runLimiter.acquire(environments.keySet())) {
            runId = runHistoryService.reserveId();
            VariableContext start = VariableContext.start(variables, environmentValues, new RunInfo(runId, 1, startedAt));
            RunLimiter.RunDeadline deadline = runLimiter.startDeadline();
            summary = dataset == null
                    ? runOnce(steps, environments, start, deadline)
                    : runIterations(steps, environments, start, dataset, deadline);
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
        runHistoryService.record(NewRun.multiProject(runId, RunKind.SCENARIO, scenario.id(), scenario.name(),
                environments.values(), startedAt, durationMs, summary.passed(), passedCount, totalCount, response,
                trigger));
        return response.withRunId(runId);
    }

    /** Çalıştırmanın sonucu; yanıt bundan kurulur. Veri seti yoksa iterasyon alanları null. */
    private record Summary(boolean passed, int passedSteps, int totalSteps, String stopReason, List<StepResult> steps,
                           Integer passedIterations, Integer totalIterations, List<IterationResult> iterations) {
    }

    /** Veri seti yok: adımlar bir kez çalışır. */
    private Summary runOnce(List<RunStep> steps, Map<Long, ProjectEnvironment> environments,
                            VariableContext context, RunLimiter.RunDeadline deadline) {
        StepsOutcome outcome = runSteps(steps, environments, context, deadline, true);
        return new Summary(outcome.passedSteps() == steps.size(), outcome.passedSteps(), steps.size(),
                outcome.stopReason(), outcome.results(), null, null, null);
    }

    /** Veri seti var: adımlar her satır için bir kez (bir iterasyon) çalışır. */
    private Summary runIterations(List<RunStep> steps, Map<Long, ProjectEnvironment> environments,
                                  VariableContext start, DatasetRows dataset, RunLimiter.RunDeadline deadline) {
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
            // Her iterasyon başlangıç bağlamının KOPYASIYLA (+ satırın türlü değerleri, {{run.iteration}}) başlar.
            VariableContext context = start.forIteration(dataset.typed(row), index);
            StepsOutcome outcome = runSteps(steps, environments, context, deadline, false);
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
            iterations.add(new IterationResult(index, row, iterationStatus(passed, outcome.results()),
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
     * Her adımda önce KOŞUL (varsa): sağlanmazsa adım çalışmadan atlanır ama senaryo sürer (geçen sayılır);
     * hesaplanamazsa (tanımsız değişken, sıfıra bölme...) adım kalır. Sonra türüne göre:
     *   REQUEST       testi çalıştırır; çıktıları ({{steps.anahtar.httpStatus}}, çekilenler) TestRunner yazar
     *   DELAY         bekler
     *   SET_VARIABLE  formülleri hesaplar; sonuçlar {{ad}} ve {{steps.anahtar.ad}} olarak kullanılır
     *
     * @param context         bu çalıştırmanın (iterasyonun) bağlamı; adımlar çıktılarını buna ekler
     * @param regressionCheck veri setli iterasyonlarda false (bkz. TestRunner.run)
     */
    private StepsOutcome runSteps(List<RunStep> steps, Map<Long, ProjectEnvironment> environments,
                                  VariableContext context, RunLimiter.RunDeadline deadline, boolean regressionCheck) {
        List<StepResult> results = new ArrayList<>();
        boolean stopped = false;
        String stopReason = null;
        int passedSteps = 0;
        for (int i = 0; i < steps.size(); i++) {
            RunStep step = steps.get(i);
            StepView view = new StepView(step, i + 1, environments);
            // İlk adım her zaman çalışır; sonrakilerden önce süre sınırına bakılır.
            if (!stopped && i > 0 && deadline.isOver()) {
                stopped = true;
                stopReason = deadline.stopReason(steps.size() - i, "adım");
            }
            if (stopped) {
                results.add(view.result(StepStatus.SKIPPED, null, null, null, null, null));
                continue;
            }

            // 1. Koşul
            String condition = null;
            if (step.step().condition() != null) {
                StepEvaluator.Condition check = StepEvaluator.condition(step.step().condition(), context);
                condition = check.shown();
                if (check.error() != null) {
                    stopped = true;
                    results.add(view.result(StepStatus.FAILED, condition, "Koşul hesaplanamadı: " + check.error(),
                            null, null, null));
                    continue;
                }
                if (!check.holds()) {
                    passedSteps++;
                    results.add(view.result(StepStatus.SKIPPED, condition, "Koşul sağlanmadı; adım çalıştırılmadı.",
                            null, null, null));
                    continue;
                }
            }

            // 2. Adımın kendisi
            StepResult result = switch (step.type()) {
                case REQUEST -> {
                    TestCaseResponse testCase = step.testCase();
                    TestRunner.Outcome outcome = testRunner.run(testCase,
                            environments.get(testCase.projectId()).environment(), context, regressionCheck, step.key(), deadline);
                    TestRunResponse response = outcome.response();
                    StepStatus status = response.passed() ? StepStatus.PASSED
                            : response.ambiguous() ? StepStatus.AMBIGUOUS : StepStatus.FAILED;
                    yield view.result(status, condition,
                            status == StepStatus.AMBIGUOUS
                                    ? "Sonuç belirsiz; kalan adımlar çalıştırılmadı (bilinmeyen bir duruma dayanırlardı)."
                                    : null,
                            null, null, response);
                }
                case DELAY -> {
                    Duration wait = Duration.ofMillis(step.step().delayMs());
                    if (wait.compareTo(deadline.remaining()) > 0) {
                        stopReason = deadline.waitStopReason(wait, steps.size() - i, "adım");
                        yield view.result(StepStatus.SKIPPED, condition, null, null, null, null);
                    }
                    yield delay(view, condition, wait);
                }
                case SET_VARIABLE -> {
                    Instant startedAt = Instant.now();
                    StepEvaluator.Assigned assigned = StepEvaluator.assign(step.step().assignments(), context);
                    context.putStep(step.key(), assigned.outputs());
                    yield view.result(assigned.error() == null ? StepStatus.PASSED : StepStatus.FAILED, condition,
                            assigned.error() == null ? null : "Formül hesaplanamadı: " + assigned.error(),
                            Duration.between(startedAt, Instant.now()).toMillis(), assigned.variables(), null);
                }
            };
            results.add(result);
            if (result.status() == StepStatus.PASSED) {
                passedSteps++;
            } else {
                // Kalan adım ya da süre sınırına takılan bekleme: kalan adımlar çalışmaz.
                stopped = true;
            }
        }
        return new StepsOutcome(results, passedSteps, stopReason);
    }

    // Belirsiz bir adım iterasyonu da belirsiz yapar: o satırın verisiyle işlemin yapılıp yapılmadığı bilinmiyor.
    private static StepStatus iterationStatus(boolean passed, List<StepResult> steps) {
        if (passed) {
            return StepStatus.PASSED;
        }
        return steps.stream().anyMatch(s -> s.status() == StepStatus.AMBIGUOUS) ? StepStatus.AMBIGUOUS
                : StepStatus.FAILED;
    }

    /**
     * Bekleme adımı. Uygulama kapanırken iş parçacığı kesilirse (interrupt) bekleme yarıda biter ve adım kalır;
     * "kesildi" bilgisi Thread'e geri yazılır ki üst katmanlar da kapanışı görsün.
     */
    private static StepResult delay(StepView view, String condition, Duration wait) {
        Instant startedAt = Instant.now();
        try {
            Thread.sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return view.result(StepStatus.FAILED, condition, "Bekleme yarıda kesildi (uygulama kapanıyor olabilir).",
                    Duration.between(startedAt, Instant.now()).toMillis(), null, null);
        }
        return view.result(StepStatus.PASSED, condition, wait.toMillis() + " ms beklendi.",
                Duration.between(startedAt, Instant.now()).toMillis(), null, null);
    }

    /** Bir adımın sonuç satırının değişmeyen kısmı (numara, anahtar, ad, test ve proje); durum ve ayrıntı eklenir. */
    private record StepView(RunStep step, int position, Map<Long, ProjectEnvironment> environments) {

        StepResult result(StepStatus status, String condition, String message, Long durationMs,
                          List<ScenarioRunResponse.AssignedVariable> variables, TestRunResponse result) {
            TestCaseResponse testCase = step.testCase();
            ProjectEnvironment target = testCase == null ? null : environments.get(testCase.projectId());
            return new StepResult(position, step.key(), step.type(), step.displayName(),
                    testCase == null ? null : testCase.id(),
                    testCase == null ? null : testCase.name(),
                    target == null ? null : target.projectId(),
                    target == null ? null : target.projectName(),
                    status, condition, message, durationMs, variables, result);
        }
    }
}
