package com.demir.testhub.rerun;

import com.demir.testhub.access.AccessService;
import com.demir.testhub.access.AccessTarget;
import com.demir.testhub.access.Permission;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.execution.SecretMasker;
import com.demir.testhub.history.RunDetailResponse;
import com.demir.testhub.history.RunHistoryService;
import com.demir.testhub.history.RunKind;
import com.demir.testhub.history.RunOrigin;
import com.demir.testhub.history.RunStartedResponse;
import com.demir.testhub.history.RunStatus;
import com.demir.testhub.history.RunSummaryResponse;
import com.demir.testhub.scenario.ScenarioRunService;
import com.demir.testhub.suite.SuiteRunService;
import com.demir.testhub.suite.TestSuiteService;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.testrun.MultiProjectRunRequest;
import com.demir.testhub.testrun.TestRunRequest;
import com.demir.testhub.testrun.TestRunService;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Geçmişteki bir çalıştırmayı aynı GİRDİLERLE (ortamlar, değişkenler) ama GÜNCEL TANIMLARLA yeniden başlatır.
 *
 * Neden anlık görüntüdeki eski tanımla değil? Tekrarın amacı "düzelttim, şimdi geçiyor mu?" sorusu: düzeltilen şey
 * test edilen API de olabilir testin kendisi de. Eski tanımla çalışsa testte yapılan düzeltme görünmezdi. Ne değiştiği
 * geçmişteki "Çalıştırılan tanım" sekmesinde görülür.
 *
 * Girdiler anlık görüntüden (V24) okunur. Değişkenlerden yalnızca varsayılandan FARKLI olanlar taşınır: aynı olan o
 * günkü varsayılandı; varsayılan sonradan düzeltildiyse yenisi geçerli olmalı.
 */
@Service
public class RerunService {

    private final RunHistoryService runHistoryService;
    private final TestRunService testRunService;
    private final SuiteRunService suiteRunService;
    private final TestSuiteService testSuiteService;
    private final ScenarioRunService scenarioRunService;
    private final JsonMapper jsonMapper;
    private final AccessService accessService;

    public RerunService(RunHistoryService runHistoryService, TestRunService testRunService,
                        SuiteRunService suiteRunService, TestSuiteService testSuiteService,
                        ScenarioRunService scenarioRunService, JsonMapper jsonMapper,
                        AccessService accessService) {
        this.runHistoryService = runHistoryService;
        this.testRunService = testRunService;
        this.suiteRunService = suiteRunService;
        this.testSuiteService = testSuiteService;
        this.scenarioRunService = scenarioRunService;
        this.jsonMapper = jsonMapper;
        this.accessService = accessService;
    }

    /**
     * @param onlyFailed yalnızca test setinde: geçmeyen testler (kalanlar ve süre sınırı/iptal yüzünden çalışmayanlar)
     */
    public RunStartedResponse rerun(Long runId, boolean onlyFailed, RerunRequest request) {
        RunDetailResponse detail = runHistoryService.findById(runId);
        RunSummaryResponse run = detail.summary();
        if (run.status() == RunStatus.RUNNING) {
            throw new ConflictException("Çalıştırma #" + runId + " hâlâ sürüyor; bitince yeniden çalıştırılabilir.");
        }
        if (onlyFailed && run.kind() != RunKind.SUITE) {
            throw new BadRequestException("Yalnızca kalanları çalıştırmak test setlerinde mümkün; senaryonun adımları "
                    + "birbirine bağlıdır, baştan çalıştırılmalı.");
        }
        String stored = runHistoryService.findSnapshot(runId).snapshot();
        if (stored == null) {
            throw new ConflictException("Çalıştırma #" + runId + " çok eski: hangi ortam ve değişkenlerle çalıştığı "
                    + "saklanmamış. Kendi sayfasından yeniden çalıştırın.");
        }
        // Güncel tanım çalışacak: senaryoya/sete o günden sonra, kullanıcının yetkisi olmayan bir API eklenmiş olabilir.
        if (run.kind() != RunKind.TEST) {
            accessService.require(run.kind() == RunKind.SUITE ? AccessTarget.SUITE : AccessTarget.SCENARIO,
                    run.targetId(), Permission.RUN);
        }
        JsonNode snapshot = jsonMapper.readTree(stored);
        Map<Long, Long> environments = new LinkedHashMap<>();
        snapshot.path("environments").forEach(e ->
                environments.put(e.path("projectId").asLong(), e.path("environmentId").asLong()));
        Map<String, String> variables = variables(snapshot, request.variables());

        return switch (run.kind()) {
            case TEST -> {
                Map.Entry<Long, Long> selected = environments.entrySet().iterator().next();
                yield testRunService.start(selected.getKey(), run.targetId(),
                        new TestRunRequest(selected.getValue(), variables), RunOrigin.rerun(runId, false));
            }
            case SCENARIO -> scenarioRunService.start(run.targetId(),
                    new MultiProjectRunRequest(environments, variables), RunOrigin.rerun(runId, false));
            case SUITE -> rerunSuite(detail, snapshot, onlyFailed, new MultiProjectRunRequest(environments, variables));
        };
    }

    private RunStartedResponse rerunSuite(RunDetailResponse detail, JsonNode snapshot, boolean onlyFailed,
                                          MultiProjectRunRequest request) {
        RunSummaryResponse run = detail.summary();
        TestSuiteService.Loaded suite = testSuiteService.load(run.targetId());
        int allTests = suite.testCases().size();
        // Asıl çalıştırma da yalnızca kalanlarsa tekrarı aynı testlerle olur; set baştan çalışmaz.
        if (onlyFailed || run.partial()) {
            Set<Long> wanted = idsOf(snapshot);
            if (onlyFailed && detail.result() != null) {
                for (JsonNode test : jsonMapper.readTree(detail.result()).path("results")) {
                    if (test.path("passed").asBoolean(false)) {
                        wanted.remove(test.path("testCaseId").asLong());
                    }
                }
            }
            if (wanted.isEmpty()) {
                throw new ConflictException("Çalıştırma #" + run.id() + " içinde kalan test yok.");
            }
            suite = suite.only(wanted);
            if (suite.testCases().isEmpty()) {
                throw new ConflictException("Çalıştırılacak testler artık '" + run.targetName() + "' test setinde değil.");
            }
        }
        boolean partial = suite.testCases().size() < allTests;
        return suiteRunService.startLoaded(suite, request, RunOrigin.rerun(run.id(), partial));
    }

    /** Asıl çalıştırmada setteki testler (çalışamadan kalanlar dahil). */
    private static Set<Long> idsOf(JsonNode snapshot) {
        Set<Long> ids = new HashSet<>();
        snapshot.path("definition").path("testCaseIds").forEach(id -> ids.add(id.asLong()));
        return ids;
    }

    /**
     * Asıl çalıştırmada elle girilmiş değişkenler + bu istekle verilenler (verilen kazanır).
     *
     * Adı token/şifre gibi olanların değeri geçmişe "****" yazılır (RunSnapshot). Onları tahmin edemeyiz; "****"
     * değeriyle çalıştırmak ise anlaşılmaz bir 401 olurdu. Bu yüzden yeniden verilmeleri istenir.
     */
    private static Map<String, String> variables(JsonNode snapshot, Map<String, String> given) {
        JsonNode defaults = snapshot.path("definition").path("defaultVariables");
        Map<String, String> result = new LinkedHashMap<>();
        List<String> lost = new ArrayList<>();
        snapshot.path("variables").properties().forEach(entry -> {
            String name = entry.getKey();
            String value = entry.getValue().asString("");
            if (Variables.isSecretName(name) && SecretMasker.MASK.equals(value)) {
                if (!given.containsKey(name)) {
                    lost.add(name);
                }
            } else if (!defaults.has(name) || !value.equals(defaults.path(name).asString(""))) {
                result.put(name, value);
            }
        });
        if (!lost.isEmpty()) {
            throw new BadRequestException("Şu değişkenler sır olduğu için geçmişte saklanmadı, yeniden girilmeli: "
                    + String.join(", ", lost));
        }
        result.putAll(given);
        return result;
    }
}
