package com.demir.testhub.suite;

import com.demir.testhub.environment.EnvironmentChoice;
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

    public SuiteRunService(TestSuiteService testSuiteService, EnvironmentService environmentService,
                           EnvironmentVariableService environmentVariableService, TestRunner testRunner, RunHistoryService runHistoryService, RunLimiter runLimiter) {
        this.testSuiteService = testSuiteService;
        this.environmentService = environmentService;
        this.environmentVariableService = environmentVariableService;
        this.testRunner = testRunner;
        this.runHistoryService = runHistoryService;
        this.runLimiter = runLimiter;
    }

    /** Kullanıcının ekrandan/API'den başlattığı çalıştırma. */
    public SuiteRunResponse run(Long suiteId, MultiProjectRunRequest request) {
        return run(suiteId, request, RunTrigger.MANUAL);
    }

    /**
     * @param trigger zamanlayıcı SCHEDULE verir; geçmişte ve denetim kaydında öyle görünür.
     *                Kurallar (404, 400, 429, süre sınırı) iki durumda da aynıdır.
     */
    public SuiteRunResponse run(Long suiteId, MultiProjectRunRequest request, RunTrigger trigger) {
        TestSuiteService.Loaded loaded = testSuiteService.load(suiteId);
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

        Instant startedAt = Instant.now();
        List<TestRunResponse> results = new ArrayList<>();
        String stopReason = null;
        int passedTests = 0;
        long runId;
        try (RunLimiter.Permit permit = runLimiter.acquire(environments.keySet())) {
            runId = runHistoryService.reserveId();
            VariableContext start = VariableContext.start(variables, environmentValues, new RunInfo(runId, 1, startedAt));
            RunLimiter.RunDeadline deadline = runLimiter.startDeadline();
            for (TestCaseResponse testCase : testCases) {
                // İlk test her zaman çalışır; sonrakilerden önce süre sınırına bakılır.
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
            }
        }

        // Toplam, takımdaki test sayısıdır: süre sınırı yüzünden çalışmayan testler "geçti" sayılmaz.
        int total = testCases.size();
        boolean passed = passedTests == total;
        long durationMs = Duration.between(startedAt, Instant.now()).toMillis();
        TestSuiteResponse suite = loaded.suite();
        String environmentSummary = ProjectEnvironment.summary(environments.values());
        log.info("Takım çalıştı: '{}' ortam={} -> {} ({}/{} test, {} ms)", suite.name(), environmentSummary,
                passed ? "GEÇTİ" : "KALDI", passedTests, total, durationMs);
        SuiteRunResponse response = new SuiteRunResponse(suite.id(), suite.name(),
                EnvironmentChoice.from(environments.values()), startedAt, durationMs, passed, passedTests, total, stopReason, results, null);
        runHistoryService.record(NewRun.multiProject(runId, RunKind.SUITE, suite.id(), suite.name(),
                environments.values(), startedAt, durationMs, passed, passedTests, total, response, trigger,
                snapshot));
        return response.withRunId(runId);
    }
}
