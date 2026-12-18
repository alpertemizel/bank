package com.demir.testhub.suite;

import com.demir.testhub.environment.EnvironmentChoice;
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
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.testrun.MultiProjectRunRequest;
import com.demir.testhub.testrun.RunSnapshot;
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
 * Takım motoru: takımdaki testleri sırayla çalıştırır. Her test kendi projesinin seçilen ortamına gider
 * (takım farklı projelerin testlerini içerebilir, V14).
 *
 * Senaryodan iki farkı var:
 * 1. Her test AYNI girdi değişkenleriyle başlar; bir testin çektiği değişken diğerine geçmez.
 *    Böylece testlerin sırası sonucu etkilemez (bağımsız testlerin beklenen özelliği).
 * 2. Bir test kalsa da (ya da isteği hiç gönderilemese de) sonraki testler çalışır. Regresyon
 *    taramasında amaç "kaç test bozuldu?" sorusunu tek seferde yanıtlamak.
 *
 * Sınırlar (RunLimiter): takım dokunduğu her projede bir yer kaplar (doluysa 429). Takımın toplam süresi
 * testhub.limits.max-run-duration'ı aşarsa kalan testler çalıştırılmaz; takım KALDI sayılır ve stopReason
 * nedenini söyler (200 testlik bir takım, her test 30 sn zaman aşımına düşerse 100 dk sürebilirdi).
 *
 * Beklenen ya da arka planda (Faz 6a, bkz. RunLauncher): run() sonucu bekler, start() numarayı hemen döner. İptal
 * edilirse sürmekte olan test biter, kalanlar çalıştırılmaz; stopReason "Çalıştırma iptal edildi; kalan 3 test ...".
 *
 * @Transactional değil: dış istekler sürerken veritabanı bağlantısı tutulmasın (bkz. RequestExecutor).
 */
@Service
public class SuiteRunService {

    private static final Logger log = LoggerFactory.getLogger(SuiteRunService.class);

    private final TestSuiteService testSuiteService;
    private final EnvironmentService environmentService;
    private final EnvironmentVariableService environmentVariableService;
    private final TestRunner testRunner;
    private final RunHistoryService runHistoryService;
    private final RunLimiter runLimiter;
    private final RunLauncher runLauncher;

    public SuiteRunService(TestSuiteService testSuiteService, EnvironmentService environmentService,
                           EnvironmentVariableService environmentVariableService, TestRunner testRunner,
                           RunHistoryService runHistoryService, RunLimiter runLimiter, RunLauncher runLauncher) {
        this.testSuiteService = testSuiteService;
        this.environmentService = environmentService;
        this.environmentVariableService = environmentVariableService;
        this.testRunner = testRunner;
        this.runHistoryService = runHistoryService;
        this.runLimiter = runLimiter;
        this.runLauncher = runLauncher;
    }

    /**
     * Takımı çalıştırır ve sonucunu döner.
     *
     * @param origin zamanlayıcı SCHEDULE verir; geçmişte ve denetim kaydında öyle görünür.
     *                Kurallar (404, 400, 429, süre sınırı) iki durumda da aynıdır.
     */
    public SuiteRunResponse run(Long suiteId, MultiProjectRunRequest request, RunOrigin origin) {
        Prepared prepared = prepare(testSuiteService.load(suiteId), request, origin);
        return runLauncher.runAndWait(prepared.run(), prepared.permit(), "test", active -> execute(prepared, active));
    }

    /** Takımı arka planda başlatır; sonucu GET /api/runs/{runId} ile izlenir. */
    public RunStartedResponse start(Long suiteId, MultiProjectRunRequest request, RunOrigin origin) {
        return startLoaded(testSuiteService.load(suiteId), request, origin);
    }

    /**
     * Takımın yalnızca verilen testlerini arka planda başlatır ("kalanları yeniden çalıştır", Faz 6b). Testler
     * birbirinden bağımsız olduğu için bir kısmını çalıştırmak anlamlı; senaryoda adımlar birbirine bağlı, orada yok.
     *
     * @param loaded TestSuiteService.Loaded.only ile süzülmüş takım
     */
    public RunStartedResponse startLoaded(TestSuiteService.Loaded loaded, MultiProjectRunRequest request,
                                          RunOrigin origin) {
        Prepared prepared = prepare(loaded, request, origin);
        return runLauncher.runInBackground(prepared.run(), prepared.permit(), "test",
                active -> execute(prepared, active));
    }

    /** Denetimleri geçmiş, yeri alınmış, numarası ayrılmış bir çalıştırma: motora verilecek her şey. */
    private record Prepared(NewRun run, RunLimiter.Permit permit, TestSuiteResponse suite,
                            Map<Long, ProjectEnvironment> environments, List<TestCaseResponse> testCases,
                            Map<Long, EnvironmentValues> environmentValues, Map<String, String> variables) {
    }

    private Prepared prepare(TestSuiteService.Loaded loaded, MultiProjectRunRequest request, RunOrigin origin) {
        Map<Long, ProjectEnvironment> environments =
                environmentService.resolveSelection(loaded.projectIds(), request.environments());
        Variables.checkInput(request.variables());
        // Varsayılanlar + verilenler; eksik varsa burada 400 (zamanlamada ERROR durumu ve bu mesaj).
        Map<String, String> variables = loaded.startingVariables(request.variables(), "Eksik başlangıç değişkeni");
        List<TestCaseResponse> testCases = loaded.testCases();
        // {{env.x}} / {{secret.x}} seçilen ortamlarda tanımlı olmalı; değilse burada 400.
        Map<Long, EnvironmentValues> environmentValues = environmentVariableService.valuesFor(environments.values(),
                InputVariables.environmentRefs(testCases));
        // Anlık görüntü (V24): motorun aşağıda kullanacağı nesnelerin kendisinden; bkz. RunSnapshot.
        RunSnapshot snapshot = RunSnapshot.of(SuiteDefinition.of(loaded), testCases, null, environments.values(),
                environmentValues, variables);

        // Yer yoksa 429. Yer çalıştırma bitince (hata olsa bile) RunLauncher tarafından bırakılır.
        RunLimiter.Permit permit = runLimiter.acquire(environments.keySet());
        try {
            long runId = runHistoryService.reserveId();
            TestSuiteResponse suite = loaded.suite();
            NewRun run = NewRun.multiProject(runId, RunKind.SUITE, suite.id(), suite.name(), environments.values(),
                    Instant.now(), testCases.size(), origin, snapshot);
            return new Prepared(run, permit, suite, environments, testCases, environmentValues, variables);
        } catch (RuntimeException e) {
            permit.close();
            throw e;
        }
    }

    private RunLauncher.Finished<SuiteRunResponse> execute(Prepared prepared, ActiveRun active) {
        NewRun run = prepared.run();
        Instant startedAt = run.startedAt();
        List<TestCaseResponse> testCases = prepared.testCases();
        Map<Long, ProjectEnvironment> environments = prepared.environments();
        List<TestRunResponse> results = new ArrayList<>();
        String stopReason = null;
        int passedTests = 0;

        VariableContext start = VariableContext.start(prepared.variables(), prepared.environmentValues(),
                new RunInfo(run.id(), 1, startedAt));
        RunLimiter.RunDeadline deadline = runLimiter.startDeadline(active.cancellation());
        for (TestCaseResponse testCase : testCases) {
            // İlk test her zaman çalışır; sonrakilerden önce süre sınırına (ve iptale) bakılır.
            if (!results.isEmpty() && deadline.isOver()) {
                stopReason = deadline.stopReason(testCases.size() - results.size(), "test");
                break;
            }
            // Her test başlangıç bağlamının KOPYASIYLA çalışır: bir testin yanıttan çektiği değişken
            // diğerine geçmez, her test aynı başlangıç değerleriyle başlar.
            TestRunResponse result = testRunner.run(testCase,
                    environments.get(testCase.projectId()).environment(), start.copy(), true, deadline).response();
            if (result.passed()) {
                passedTests++;
            }
            results.add(result);
            active.progress().advance();
        }

        // Toplam, takımdaki test sayısıdır: süre sınırı ya da iptal yüzünden çalışmayan testler "geçti" sayılmaz.
        int total = testCases.size();
        boolean passed = passedTests == total;
        long durationMs = Duration.between(startedAt, Instant.now()).toMillis();
        TestSuiteResponse suite = prepared.suite();
        log.info("Takım çalıştı: '{}' ortam={} -> {} ({}/{} test, {} ms)", suite.name(), run.environmentName(),
                passed ? "GEÇTİ" : "KALDI", passedTests, total, durationMs);
        SuiteRunResponse response = new SuiteRunResponse(suite.id(), suite.name(),
                EnvironmentChoice.from(environments.values()), startedAt, durationMs, passed, passedTests, total,
                stopReason, results, null);
        return new RunLauncher.Finished<>(response.withRunId(run.id()),
                new RunOutcome(durationMs, passed, passedTests, total, response));
    }
}
