package com.demir.testhub.suite;

import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.history.NewRun;
import com.demir.testhub.history.RunHistoryService;
import com.demir.testhub.history.RunKind;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.testrun.TestRunRequest;
import com.demir.testhub.testrun.TestRunResponse;
import com.demir.testhub.testrun.TestRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Takım motoru: takımdaki testleri aynı ortamda, sırayla çalıştırır.
 *
 * Senaryodan iki farkı var:
 * 1. Her test AYNI girdi değişkenleriyle başlar; bir testin çektiği değişken diğerine geçmez.
 *    Böylece testlerin sırası sonucu etkilemez (bağımsız testlerin beklenen özelliği).
 * 2. Bir test kalsa da (ya da isteği hiç gönderilemese de) sonraki testler çalışır. Regresyon
 *    taramasında amaç "kaç test bozuldu?" sorusunu tek seferde yanıtlamak.
 *
 * @Transactional değil: dış istekler sürerken veritabanı bağlantısı tutulmasın (bkz. RequestExecutor).
 */
@Service
public class SuiteRunService {

    private static final Logger log = LoggerFactory.getLogger(SuiteRunService.class);

    private final TestSuiteService testSuiteService;
    private final EnvironmentService environmentService;
    private final TestRunner testRunner;
    private final RunHistoryService runHistoryService;

    public SuiteRunService(TestSuiteService testSuiteService, EnvironmentService environmentService,
                           TestRunner testRunner, RunHistoryService runHistoryService) {
        this.testSuiteService = testSuiteService;
        this.environmentService = environmentService;
        this.testRunner = testRunner;
        this.runHistoryService = runHistoryService;
    }

    public SuiteRunResponse run(Long projectId, Long suiteId, TestRunRequest request) {
        TestSuiteService.Loaded loaded = testSuiteService.load(projectId, suiteId);
        Environment environment = environmentService.getEnvironment(projectId, request.environmentId());
        Variables.checkInput(request.variables());

        Instant startedAt = Instant.now();
        List<TestRunResponse> results = new ArrayList<>();
        int passedTests = 0;
        for (TestCaseResponse testCase : loaded.testCases()) {
            // TestRunner girdi haritasını kopyalayarak kullanır; request.variables() değişmez,
            // bu yüzden her test aynı başlangıç değerleriyle çalışır.
            TestRunResponse result = testRunner.run(testCase, environment, request.variables()).response();
            if (result.passed()) {
                passedTests++;
            }
            results.add(result);
        }

        int total = results.size();
        boolean passed = passedTests == total;
        long durationMs = Duration.between(startedAt, Instant.now()).toMillis();
        TestSuiteResponse suite = loaded.suite();
        log.info("Takım çalıştı: '{}' ortam={} -> {} ({}/{} test, {} ms)", suite.name(), environment.getName(),
                passed ? "GEÇTİ" : "KALDI", passedTests, total, durationMs);
        SuiteRunResponse response = new SuiteRunResponse(suite.id(), suite.name(), environment.getId(),
                environment.getName(), startedAt, durationMs, passed, passedTests, total, results);
        runHistoryService.record(new NewRun(projectId, RunKind.SUITE, suite.id(), suite.name(), environment.getId(),
                environment.getName(), startedAt, durationMs, passed, passedTests, total, response));
        return response;
    }
}
