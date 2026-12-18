package com.demir.testhub.scenario;

import com.demir.testhub.dataset.DatasetRows;
import com.demir.testhub.environment.EnvironmentChoice;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.environment.EnvironmentVariableService;
import com.demir.testhub.environment.ProjectEnvironment;
import com.demir.testhub.history.ActiveRun;
import com.demir.testhub.history.NewRun;
import com.demir.testhub.history.RunHistoryService;
import com.demir.testhub.history.RunKind;
import com.demir.testhub.history.RunLauncher;
import com.demir.testhub.history.RunOutcome;
import com.demir.testhub.history.RunProgress;
import com.demir.testhub.history.RunStartedResponse;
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
import com.demir.testhub.testrun.RunSnapshot;
import com.demir.testhub.testrun.TestRunResponse;
import com.demir.testhub.testrun.TestRunner;
import com.demir.testhub.variable.EnvironmentValues;
import com.demir.testhub.variable.RunInfo;
import com.demir.testhub.variable.VariableContext;
import com.demir.testhub.variable.VariableRef;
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
 * Adım türleri (V20, V22, bkz. execute): test adımı, bekleme, "değişken ata" ve "sorgula". Her adımın isteğe bağlı bir
 * KOŞULU olabilir; koşul yanlışsa adım atlanır ama senaryo sürer (bilerek kurulmuş bir dal: "EFT ise bu adımı çalıştır").
 *
 * Bir ana adım kalırsa senaryo DURUR, kalan ana adımlar SKIPPED olur: adımlar birbirine bağımlı (ödeme oluşmadıysa
 * "ödemeyi onayla" anlamsız ve yanlış ödeme kimliğiyle istek atabilir). Birbirinden bağımsız testleri
 * toplu çalıştırmak takımın işi; orada bir testin kalması diğerlerini durdurmaz.
 *
 * Temizlik adımları (V23, Faz 4c) ana adımlardan sonra, ana adımlar nasıl biterse bitsin çalışır (geçti, kaldı,
 * belirsiz, süre sınırı doldu); Java'daki finally bloğu gibi. Ör. senaryonun oluşturduğu test ödemesini siler.
 * Sonuçları senaryonun sonucunu değiştirmez, yalnızca uyarı verir (bkz. runCleanup).
 *
 * Veri seti (V18): senaryoya bir veri seti bağlıysa adımlar her satır için baştan sona bir kez çalışır.
 * Her çalışma bir İTERASYON:
 * - Kendi değişken bağlamıyla başlar: başlangıç değişkenlerinin kopyası + satırın değerleri ({{data.amount}},
 *   sütun türüyle). Bir iterasyonda çekilen token ya da ödeme kimliği sonraki iterasyona GEÇMEZ.
 * - Bir iterasyonun kalması diğerlerini durdurmaz (satırlar bağımsız girdiler). İterasyon içinde ise adımlar
 *   yine bağımlı: bir adım kalınca o iterasyonun kalan ana adımları atlanır.
 * - Temizlik her iterasyonun sonunda, o iterasyonun oluşturduklarını temizler.
 * - Regresyon kontrolü yapılmaz: her satırın yanıtı farklıdır (bkz. TestRunner.run).
 * - İterasyonlar sırayla çalışır; paralel çalıştırma sonraki bir adım.
 *
 * Sınırlar (RunLimiter): senaryo dokunduğu her projede bir yer kaplar (doluysa 429). Senaryonun toplam süresi
 * testhub.limits.max-run-duration'ı aşarsa kalan ana adımlar (veri setinde kalan iterasyonlar da) SKIPPED olur
 * ve stopReason nedenini söyler. Temizlik yine çalışır; ona sınırdan sonra testhub.limits.cleanup-grace kadar ek süre
 * verilir.
 *
 * Beklenen ya da arka planda (Faz 6a, bkz. RunLauncher): run() sonucu bekler, start() numarayı hemen döner. İptal
 * süre sınırıyla aynı yoldan işler: sürmekte olan istek biter, kalan ana adımlar/iterasyonlar SKIPPED olur, Bekle
 * adımı ve sorgulama aralığı hemen uyanır, temizlik yine çalışır (ek süre iptal anından başlar).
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
    private final StepPoller stepPoller;
    private final RunHistoryService runHistoryService;
    private final RunLimiter runLimiter;
    private final RunLauncher runLauncher;

    // StepPoller paket içi (package-private) bir sınıf; bu yüzden kurucu da paket içi. Spring yine de çağırabilir.
    ScenarioRunService(ScenarioService scenarioService, EnvironmentService environmentService,
                       EnvironmentVariableService environmentVariableService, TestRunner testRunner,
                       StepPoller stepPoller, RunHistoryService runHistoryService, RunLimiter runLimiter,
                       RunLauncher runLauncher) {
        this.scenarioService = scenarioService;
        this.environmentService = environmentService;
        this.environmentVariableService = environmentVariableService;
        this.testRunner = testRunner;
        this.stepPoller = stepPoller;
        this.runHistoryService = runHistoryService;
        this.runLimiter = runLimiter;
        this.runLauncher = runLauncher;
    }

    public ScenarioRunResponse run(Long scenarioId, MultiProjectRunRequest request) {
        return run(scenarioId, request, RunTrigger.MANUAL);
    }

    /**
     * Senaryoyu çalıştırır ve sonucunu döner (bkz. RunLauncher.runAndWait).
     *
     * @param trigger elle (MANUAL) mi, zamanlayıcıdan (SCHEDULE) mı; geçmişte görünür.
     */
    public ScenarioRunResponse run(Long scenarioId, MultiProjectRunRequest request, RunTrigger trigger) {
        Prepared prepared = prepare(scenarioId, request, trigger);
        return runLauncher.runAndWait(prepared.run(), prepared.permit(), prepared.unit(),
                active -> execute(prepared, active));
    }

    /** Senaryoyu arka planda başlatır (Faz 6a); sonucu GET /api/runs/{runId} ile izlenir. */
    public RunStartedResponse start(Long scenarioId, MultiProjectRunRequest request) {
        Prepared prepared = prepare(scenarioId, request, RunTrigger.MANUAL);
        return runLauncher.runInBackground(prepared.run(), prepared.permit(), prepared.unit(),
                active -> execute(prepared, active));
    }

    /** Denetimleri geçmiş, yeri alınmış, numarası ayrılmış bir çalıştırma: motora verilecek her şey. */
    private record Prepared(NewRun run, RunLimiter.Permit permit, ScenarioService.Loaded loaded,
                            Map<Long, ProjectEnvironment> environments, Map<Long, EnvironmentValues> environmentValues,
                            Map<String, String> variables) {

        /** İlerleme neyi sayar: veri setinde iterasyonları, yoksa ana adımları. */
        String unit() {
            return loaded.dataset() == null ? "adım" : "iterasyon";
        }
    }

    // Tüm denetimler burada, ilk istekten ÖNCE: hata varsa (404/400/429) çalıştırma hiç başlamaz, kayıt yazılmaz.
    private Prepared prepare(Long scenarioId, MultiProjectRunRequest request, RunTrigger trigger) {
        ScenarioService.Loaded loaded = scenarioService.load(scenarioId);
        Map<Long, ProjectEnvironment> environments =
                environmentService.resolveSelection(loaded.projectIds(), request.environments());
        Variables.checkInput(request.variables());
        // Eksik değişken, veri setinin hazır olup olmadığı ve adım başvuruları burada denetlenir.
        Map<String, String> variables = loaded.startingVariables(request.variables(), "Eksik başlangıç değişkeni");
        // {{env.x}} / {{secret.x}} seçilen ortamlarda tanımlı olmalı; değilse burada 400.
        Map<Long, EnvironmentValues> environmentValues = environmentVariableService.valuesFor(environments.values(),
                InputVariables.environmentRefs(loaded.testCases()));
        // Anlık görüntü (V24): denetimler geçti, ilk istek henüz gitmedi. Motorun aşağıda kullanacağı nesnelerin
        // (adımlar, testler, veri seti, ortamlar, değişkenler) kendisinden kurulur; saklanan = çalışan.
        RunSnapshot snapshot = RunSnapshot.of(ScenarioDefinition.of(loaded), loaded.testCases(), loaded.dataset(),
                environments.values(), environmentValues, variables);

        // Yer yoksa 429. Yer çalıştırma bitince (hata olsa bile) RunLauncher tarafından bırakılır.
        RunLimiter.Permit permit = runLimiter.acquire(environments.keySet());
        try {
            long runId = runHistoryService.reserveId();
            ScenarioResponse scenario = loaded.scenario();
            // Geçmiş listesindeki "8/10": veri setinde iterasyon, yoksa adım sayısı.
            int total = loaded.dataset() == null ? mainCount(loaded.steps()) : loaded.dataset().rows().size();
            NewRun run = NewRun.multiProject(runId, RunKind.SCENARIO, scenario.id(), scenario.name(),
                    environments.values(), Instant.now(), total, trigger, snapshot);
            return new Prepared(run, permit, loaded, environments, environmentValues, variables);
        } catch (RuntimeException e) {
            permit.close();
            throw e;
        }
    }

    private RunLauncher.Finished<ScenarioRunResponse> execute(Prepared prepared, ActiveRun active) {
        NewRun run = prepared.run();
        Instant startedAt = run.startedAt();
        Map<Long, ProjectEnvironment> environments = prepared.environments();
        List<RunStep> steps = prepared.loaded().steps();
        DatasetRows dataset = prepared.loaded().dataset();
        VariableContext start = VariableContext.start(prepared.variables(), prepared.environmentValues(),
                new RunInfo(run.id(), 1, startedAt));
        // İptal işareti süre sınırına bağlı: süre sınırına bakan her yer iptali de görür.
        RunLimiter.RunDeadline deadline = runLimiter.startDeadline(active.cancellation());
        Summary summary = dataset == null
                ? runOnce(steps, environments, start, deadline, active.progress())
                : runIterations(steps, environments, start, dataset, deadline, active.progress());

        long durationMs = Duration.between(startedAt, Instant.now()).toMillis();
        ScenarioResponse scenario = prepared.loaded().scenario();
        String environmentSummary = run.environmentName();
        if (dataset == null) {
            log.info("Senaryo çalıştı: '{}' ortam={} -> {} ({}/{} adım, {} ms)", scenario.name(), environmentSummary,
                    summary.passed() ? "GEÇTİ" : "KALDI", summary.passedSteps(), summary.totalSteps(), durationMs);
        } else {
            log.info("Senaryo çalıştı: '{}' veri seti='{}' ortam={} -> {} ({}/{} iterasyon, {} ms)", scenario.name(),
                    dataset.name(), environmentSummary, summary.passed() ? "GEÇTİ" : "KALDI",
                    summary.passedIterations(), summary.totalIterations(), durationMs);
        }
        if (summary.cleanupWarning() != null) {
            log.warn("Senaryo '{}': {}", scenario.name(), summary.cleanupWarning());
        }
        ScenarioRunResponse response = new ScenarioRunResponse(scenario.id(), scenario.name(),
                EnvironmentChoice.from(environments.values()), startedAt, durationMs, summary.passed(),
                summary.passedSteps(), summary.totalSteps(), summary.stopReason(), summary.cleanupWarning(),
                summary.steps(), null, dataset == null ? null : dataset.ref(), summary.passedIterations(),
                summary.totalIterations(), summary.iterations());
        // Geçmiş listesindeki "8/10": veri setinde iterasyon, yoksa adım sayısı.
        int passedCount = dataset == null ? summary.passedSteps() : summary.passedIterations();
        int totalCount = dataset == null ? summary.totalSteps() : summary.totalIterations();
        return new RunLauncher.Finished<>(response.withRunId(run.id()),
                new RunOutcome(durationMs, summary.passed(), passedCount, totalCount, response));
    }

    /** Çalıştırmanın sonucu; yanıt bundan kurulur. Veri seti yoksa iterasyon alanları null. */
    private record Summary(boolean passed, int passedSteps, int totalSteps, String stopReason, String cleanupWarning,
                           List<StepResult> steps, Integer passedIterations, Integer totalIterations,
                           List<IterationResult> iterations) {
    }

    /** Veri seti yok: adımlar bir kez çalışır. Geçen/toplam adım sayısı yalnızca ana adımları sayar. */
    private Summary runOnce(List<RunStep> steps, Map<Long, ProjectEnvironment> environments,
                            VariableContext context, RunLimiter.RunDeadline deadline, RunProgress progress) {
        StepsOutcome outcome = runSteps(steps, environments, context, deadline, true, progress);
        int mainSteps = mainCount(steps);
        return new Summary(outcome.passedSteps() == mainSteps, outcome.passedSteps(), mainSteps,
                outcome.stopReason(), outcome.cleanupWarning(), outcome.results(), null, null, null);
    }

    /** Veri seti var: adımlar her satır için bir kez (bir iterasyon) çalışır. */
    private Summary runIterations(List<RunStep> steps, Map<Long, ProjectEnvironment> environments,
                                  VariableContext start, DatasetRows dataset, RunLimiter.RunDeadline deadline,
                                  RunProgress progress) {
        List<Map<String, String>> rows = dataset.rows();
        int mainSteps = mainCount(steps);
        List<IterationResult> iterations = new ArrayList<>();
        int passedIterations = 0;
        int passedSteps = 0;
        int detailedFailures = 0;
        int cleanupWarnings = 0;
        String stopReason = null;

        for (int r = 0; r < rows.size(); r++) {
            Map<String, String> row = rows.get(r);
            int index = r + 1;
            // İlk iterasyon her zaman başlar; sonrakilerden önce süre sınırına (ve iptale) bakılır. Başlamayan
            // iterasyon hiçbir şey oluşturmadığı için temizliği de çalışmaz.
            if (stopReason == null && r > 0 && deadline.isOver()) {
                stopReason = deadline.stopReason(rows.size() - r, "iterasyon");
            }
            if (stopReason != null) {
                iterations.add(new IterationResult(index, row, StepStatus.SKIPPED, 0, 0, true, List.of(), null));
                continue;
            }

            Instant iterationStart = Instant.now();
            // Her iterasyon başlangıç bağlamının KOPYASIYLA (+ satırın türlü değerleri, {{run.iteration}}) başlar.
            VariableContext context = start.forIteration(dataset.typed(row), index);
            // Veri setinde ilerleme iterasyon iterasyon sayılır; adım adım değil (null).
            StepsOutcome outcome = runSteps(steps, environments, context, deadline, false, null);
            progress.advance();
            long iterationMs = Duration.between(iterationStart, Instant.now()).toMillis();
            boolean passed = outcome.passedSteps() == mainSteps;
            if (passed) {
                passedIterations++;
            }
            passedSteps += outcome.passedSteps();
            if (outcome.cleanupWarning() != null) {
                cleanupWarnings++;
            }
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
                    outcome.passedSteps(), iterationMs, detailed, results, outcome.cleanupWarning()));
        }

        String cleanupWarning = cleanupWarnings == 0 ? null : cleanupWarnings
                + " iterasyonda temizlik tamamlanamadı; test verisi kalmış olabilir. Ayrıntısı iterasyonların temizlik "
                + "adımlarında. Senaryonun sonucu bundan etkilenmez.";
        return new Summary(passedIterations == rows.size(), passedSteps, mainSteps * rows.size(), stopReason,
                cleanupWarning, List.of(), passedIterations, rows.size(), iterations);
    }

    /**
     * Adımların sonucu.
     *
     * @param results        her adımın sonucu: önce ana adımlar, sonra temizlik adımları
     * @param passedSteps    geçen ANA adım sayısı (temizlik sayılmaz)
     * @param stopReason     ana adımlar süre sınırı yüzünden durduysa nedeni; yoksa null
     * @param cleanupWarning temizlik tamamlanamadıysa uyarı; yoksa null
     */
    private record StepsOutcome(List<StepResult> results, int passedSteps, String stopReason, String cleanupWarning) {
    }

    /**
     * Önce ana adımları sırayla çalıştırır: biri kalınca ya da süre dolunca kalan ana adımlar SKIPPED olur. Sonra,
     * ana adımlar nasıl biterse bitsin, temizlik adımlarını (bkz. runCleanup).
     *
     * @param context         bu çalıştırmanın (iterasyonun) bağlamı; adımlar çıktılarını buna ekler
     * @param regressionCheck veri setli iterasyonlarda false (bkz. TestRunner.run)
     * @param progress        her biten ana adımda artırılır; veri setinde null (orada iterasyonlar sayılır)
     */
    private StepsOutcome runSteps(List<RunStep> steps, Map<Long, ProjectEnvironment> environments,
                                  VariableContext context, RunLimiter.RunDeadline deadline, boolean regressionCheck,
                                  RunProgress progress) {
        int mainSteps = mainCount(steps);
        List<StepResult> results = new ArrayList<>();
        boolean stopped = false;
        String stopReason = null;
        int passedSteps = 0;
        for (int i = 0; i < mainSteps; i++) {
            RunStep step = steps.get(i);
            StepView view = new StepView(step, i + 1, environments);
            // İlk adım her zaman çalışır; sonrakilerden önce süre sınırına (ve iptale) bakılır.
            if (!stopped && i > 0 && deadline.isOver()) {
                stopped = true;
                stopReason = deadline.stopReason(mainSteps - i, "adım");
            }
            if (stopped) {
                results.add(view.result(StepStatus.SKIPPED, null, null, null, null, null));
                continue;
            }
            Executed executed = execute(step, view, environments, context, deadline, regressionCheck,
                    mainSteps - i - 1);
            results.add(executed.result());
            if (progress != null) {
                progress.advance();
            }
            if (executed.stopReason() != null) {
                stopReason = executed.stopReason();
            }
            if (executed.ok()) {
                passedSteps++;
            } else {
                // Kalan adım ya da süre sınırına takılan bekleme: kalan ana adımlar çalışmaz.
                stopped = true;
            }
        }
        String cleanupWarning = runCleanup(steps.subList(mainSteps, steps.size()), mainSteps, environments, context,
                deadline, regressionCheck, results);
        return new StepsOutcome(results, passedSteps, stopReason, cleanupWarning);
    }

    /**
     * Temizlik adımları (Faz 4c). Ana adımlar nasıl biterse bitsin çalışırlar; ana adımlardan farkları:
     * - Biri kalınca diğerleri yine çalışır: "ödemeyi sil" kaldı diye "müşteriyi sil"den vazgeçilmez.
     * - Süre sınırı dolmuş olsa da çalışırlar, ama sınırsız değil: sınırdan sonra en fazla
     *   testhub.limits.cleanup-grace (30 sn). O da dolarsa kalan temizlik adımları çalışmaz.
     * - Önceki bir adımın çıktısını ({{steps.olustur.id}}) kullanan adım, o çıktı yoksa (adım çalışmadı ya da değeri
     *   üretemedi) ATLANIR: silinecek bir şey oluşmamış, hata sayılmaz. Bunu koşulla da açıkça yazmak mümkün:
     *   {{steps.olustur.httpStatus}} == 201.
     * - Sonuçları senaryonun sonucunu değiştirmez: kalan, belirsiz ya da süre yetmediği için çalışmayan bir temizlik
     *   adımı varsa yalnızca uyarı döner ("test verisi kalmış olabilir").
     *
     * @param cleanup temizlik adımları
     * @param offset  ana adım sayısı; temizlik adımlarının numarası bundan devam eder ("4. adım")
     * @param results adımların sonuçları buna eklenir
     * @return uyarı; temizlik tamamlandıysa (ya da temizlik adımı yoksa) null
     */
    private String runCleanup(List<RunStep> cleanup, int offset, Map<Long, ProjectEnvironment> environments,
                              VariableContext context, RunLimiter.RunDeadline deadline, boolean regressionCheck,
                              List<StepResult> results) {
        if (cleanup.isEmpty()) {
            return null;
        }
        RunLimiter.RunDeadline cleanupDeadline = runLimiter.cleanupDeadline(deadline);
        int failed = 0;
        int ambiguous = 0;
        int notRun = 0;
        for (int i = 0; i < cleanup.size(); i++) {
            RunStep step = cleanup.get(i);
            StepView view = new StepView(step, offset + i + 1, environments);
            if (cleanupDeadline.isOver()) {
                notRun++;
                results.add(view.result(StepStatus.SKIPPED, null, "Süre sınırı ve temizliğe verilen "
                        + RunLimiter.RunDeadline.describe(runLimiter.cleanupGrace())
                        + " ek süre doldu; adım çalıştırılmadı.", null, null, null));
                continue;
            }
            VariableRef missing = missingStepOutput(step, context);
            if (missing != null) {
                results.add(view.result(StepStatus.SKIPPED, null, "{{" + missing.raw() + "}} yok ('"
                        + missing.stepKey() + "' adımı çalışmadı ya da bu değeri üretemedi); temizlenecek bir şey "
                        + "olmadığı için adım atlandı.", null, null, null));
                continue;
            }
            Executed executed = execute(step, view, environments, context, cleanupDeadline, regressionCheck, 0);
            results.add(executed.result());
            switch (executed.result().status()) {
                case FAILED -> failed++;
                case AMBIGUOUS -> ambiguous++;
                // Koşulu sağlanmayan adım bilerek atlandı (ok); ek süreye sığmayan bekleme ise çalışamadı.
                case SKIPPED -> notRun += executed.ok() ? 0 : 1;
                case PASSED -> {
                }
            }
        }
        List<String> problems = new ArrayList<>();
        if (failed > 0) {
            problems.add(failed + " adım kaldı");
        }
        if (ambiguous > 0) {
            problems.add(ambiguous + " adımın sonucu belirsiz");
        }
        if (notRun > 0) {
            problems.add(notRun + " adım süre yetmediği için çalışmadı");
        }
        return problems.isEmpty() ? null : "Temizlik tamamlanamadı (" + String.join(", ", problems)
                + "); test verisi kalmış olabilir. Senaryonun sonucu bundan etkilenmez.";
    }

    /**
     * Adımın kullandığı önceki adım çıktılarından ({{steps.x.y}}) bağlamda olmayan ilki; hepsi varsa null.
     * Adımın kendi çıktıları (doğrulamasındaki {{steps.kendisi.x}}) adım çalışınca oluşur; onlara bakılmaz.
     */
    private static VariableRef missingStepOutput(RunStep step, VariableContext context) {
        return step.allRefs().stream()
                .filter(ref -> ref.kind() == VariableRef.Kind.STEP && !ref.stepKey().equals(step.key()))
                .filter(ref -> context.lookup(ref, null) == null)
                .findFirst()
                .orElse(null);
    }

    /**
     * Bir adımın çalıştırılmasının sonucu.
     *
     * @param ok         adım geçti ya da koşulu sağlanmadığı için bilerek atlandı (senaryo sürer, geçen sayılır)
     * @param stopReason süre sınırı yüzünden durduysa nedeni (bekleme ya da sorgulama sınıra sığmadı); yoksa null
     */
    private record Executed(StepResult result, boolean ok, String stopReason) {
    }

    /**
     * Bir adımı çalıştırır. Önce KOŞUL (varsa): sağlanmazsa adım çalışmadan atlanır ama senaryo sürer;
     * hesaplanamazsa (tanımsız değişken, sıfıra bölme...) adım kalır. Sonra türüne göre:
     *   REQUEST       testi çalıştırır; çıktıları ({{steps.anahtar.httpStatus}}, çekilenler) TestRunner yazar
     *   DELAY         bekler
     *   SET_VARIABLE  formülleri hesaplar; sonuçlar {{ad}} ve {{steps.anahtar.ad}} olarak kullanılır
     *   POLL          testi bitme koşulu sağlanana kadar tekrar çalıştırır (bkz. StepPoller)
     *
     * @param deadline  ana adımlarda senaryonun süre sınırı, temizlikte ek süreli hali
     * @param remaining bu adımdan sonra kalan ana adım sayısı; durma nedenindeki "kalan 3 adım" için
     */
    private Executed execute(RunStep step, StepView view, Map<Long, ProjectEnvironment> environments,
                             VariableContext context, RunLimiter.RunDeadline deadline, boolean regressionCheck,
                             int remaining) {
        // 1. Koşul
        String condition = null;
        if (step.step().condition() != null) {
            StepEvaluator.Condition check = StepEvaluator.condition(step.step().condition(), context);
            condition = check.shown();
            if (check.error() != null) {
                return new Executed(view.result(StepStatus.FAILED, condition, "Koşul hesaplanamadı: " + check.error(),
                        null, null, null), false, null);
            }
            if (!check.holds()) {
                return new Executed(view.result(StepStatus.SKIPPED, condition,
                        "Koşul sağlanmadı; adım çalıştırılmadı.", null, null, null), true, null);
            }
        }

        // 2. Adımın kendisi
        return switch (step.type()) {
            case REQUEST -> {
                TestCaseResponse testCase = step.testCase();
                // Girdi eşlemesi (Faz 7): önce değerler hesaplanır, test yalnızca bu adımda onları {{ad}} olarak görür.
                StepEvaluator.Inputs inputs = StepEvaluator.inputs(step.step().inputList(), context);
                if (inputs.error() != null) {
                    yield new Executed(view.result(StepStatus.FAILED, condition, "Girdi hesaplanamadı: " + inputs.error()
                            + "; istek gönderilmedi.", null, inputs.shownOrNull(), null), false, null);
                }
                TestRunner.Outcome outcome = context.withStepInputs(inputs.values(), () -> testRunner.run(testCase,
                        environments.get(testCase.projectId()).environment(), context, regressionCheck, step.key(),
                        deadline));
                TestRunResponse response = outcome.response();
                StepStatus status = response.passed() ? StepStatus.PASSED
                        : response.ambiguous() ? StepStatus.AMBIGUOUS : StepStatus.FAILED;
                String message = status != StepStatus.AMBIGUOUS ? null
                        : step.phase() == StepPhase.CLEANUP ? "Sonuç belirsiz; temizlenip temizlenmediği bilinmiyor."
                        : "Sonuç belirsiz; kalan adımlar çalıştırılmadı (bilinmeyen bir duruma dayanırlardı).";
                yield new Executed(view.result(status, condition, message, null, inputs.shownOrNull(), response),
                        status == StepStatus.PASSED, null);
            }
            case DELAY -> {
                Duration wait = Duration.ofMillis(step.step().delayMs());
                if (!deadline.fits(wait)) {
                    // Sınıra kadar beklemek sonucu değiştirmez, yalnızca iş parçacığını boşa tutar: hiç beklenmez.
                    String why = deadline.isCancelled() ? deadline.cancellation().reason() + "; beklenmedi."
                            : "Süre sınırına sığmadığı için beklenmedi.";
                    yield new Executed(view.result(StepStatus.SKIPPED, condition, why, null, null, null), false,
                            deadline.waitStopReason(wait, remaining + 1, "adım"));
                }
                yield delay(view, condition, wait, deadline, remaining);
            }
            case POLL -> {
                TestCaseResponse testCase = step.testCase();
                StepEvaluator.Inputs inputs = StepEvaluator.inputs(step.step().inputList(), context);
                if (inputs.error() != null) {
                    yield new Executed(view.result(StepStatus.FAILED, condition, "Girdi hesaplanamadı: " + inputs.error()
                            + "; sorgulanmadı.", null, inputs.shownOrNull(), null), false, null);
                }
                StepPoller.Polled polled = context.withStepInputs(inputs.values(), () -> stepPoller.poll(step.step(),
                        testCase, environments.get(testCase.projectId()).environment(), context, deadline, remaining));
                yield new Executed(view.result(polled.status(), condition, polled.message(), polled.durationMs(),
                        inputs.shownOrNull(), polled.result(), polled.summary()), polled.status() == StepStatus.PASSED,
                        polled.stopReason());
            }
            case SET_VARIABLE -> {
                Instant startedAt = Instant.now();
                StepEvaluator.Assigned assigned = StepEvaluator.assign(step.step().assignments(), context);
                context.putStep(step.key(), assigned.outputs());
                StepStatus status = assigned.error() == null ? StepStatus.PASSED : StepStatus.FAILED;
                yield new Executed(view.result(status, condition,
                        assigned.error() == null ? null : "Formül hesaplanamadı: " + assigned.error(),
                        Duration.between(startedAt, Instant.now()).toMillis(), assigned.variables(), null),
                        status == StepStatus.PASSED, null);
            }
        };
    }

    /** Ana adım sayısı. Temizlik adımları hep sonda (StepRules.checkPhases): ilk temizlik adımının sırası da bu. */
    private static int mainCount(List<RunStep> steps) {
        return (int) steps.stream().filter(s -> s.phase() == StepPhase.MAIN).count();
    }

    // Belirsiz bir ana adım iterasyonu da belirsiz yapar: o satırın verisiyle işlemin yapılıp yapılmadığı bilinmiyor.
    // Temizlik adımları iterasyonun sonucunu değiştirmez.
    private static StepStatus iterationStatus(boolean passed, List<StepResult> steps) {
        if (passed) {
            return StepStatus.PASSED;
        }
        return steps.stream().anyMatch(s -> s.phase() != StepPhase.CLEANUP && s.status() == StepStatus.AMBIGUOUS)
                ? StepStatus.AMBIGUOUS : StepStatus.FAILED;
    }

    /**
     * Bekleme adımı. İptal istenirse (Faz 6a) bekleme hemen biter, adım atlanmış sayılır ve kalan ana adımlar
     * çalışmaz. Uygulama zorla kapatılırken iş parçacığı kesilirse (interrupt) bekleme yarıda biter ve adım kalır;
     * "kesildi" bilgisi Thread'e geri yazılır ki üst katmanlar da kapanışı görsün.
     *
     * @param remaining bu adımdan sonra kalan ana adım sayısı; durma nedeninde geçer
     */
    private static Executed delay(StepView view, String condition, Duration wait, RunLimiter.RunDeadline deadline,
                                  int remaining) {
        Instant startedAt = Instant.now();
        try {
            if (!deadline.sleep(wait)) {
                long waited = Duration.between(startedAt, Instant.now()).toMillis();
                return new Executed(view.result(StepStatus.SKIPPED, condition, deadline.cancellation().reason()
                        + "; bekleme yarıda bırakıldı (" + waited + " ms beklendi).", waited, null, null), false,
                        deadline.stopReason(remaining, "adım"));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Executed(view.result(StepStatus.FAILED, condition,
                    "Bekleme yarıda kesildi (uygulama kapanıyor olabilir).",
                    Duration.between(startedAt, Instant.now()).toMillis(), null, null), false, null);
        }
        return new Executed(view.result(StepStatus.PASSED, condition, wait.toMillis() + " ms beklendi.",
                Duration.between(startedAt, Instant.now()).toMillis(), null, null), true, null);
    }

    /**
     * Bir adımın sonuç satırının değişmeyen kısmı (numara, anahtar, tür, bölüm, ad, test ve proje); durum ve ayrıntı
     * eklenir.
     */
    private record StepView(RunStep step, int position, Map<Long, ProjectEnvironment> environments) {

        StepResult result(StepStatus status, String condition, String message, Long durationMs,
                          List<ScenarioRunResponse.AssignedVariable> variables, TestRunResponse result) {
            return result(status, condition, message, durationMs, variables, result, null);
        }

        StepResult result(StepStatus status, String condition, String message, Long durationMs,
                          List<ScenarioRunResponse.AssignedVariable> variables, TestRunResponse result,
                          ScenarioRunResponse.PollSummary poll) {
            TestCaseResponse testCase = step.testCase();
            ProjectEnvironment target = testCase == null ? null : environments.get(testCase.projectId());
            return new StepResult(position, step.key(), step.type(), step.phase(), step.displayName(),
                    testCase == null ? null : testCase.id(),
                    testCase == null ? null : testCase.name(),
                    target == null ? null : target.projectId(),
                    target == null ? null : target.projectName(),
                    status, condition, message, durationMs, variables, result, poll);
        }
    }
}
