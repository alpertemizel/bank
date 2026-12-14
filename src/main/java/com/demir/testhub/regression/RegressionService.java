package com.demir.testhub.regression;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.execution.ExchangeView;
import com.demir.testhub.history.RunDetailResponse;
import com.demir.testhub.history.RunHistoryService;
import com.demir.testhub.history.RunKind;
import com.demir.testhub.testcase.IgnorePath;
import com.demir.testhub.testcase.TestCase;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testcase.TestCaseService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Regresyon kontrolü: "bu test dün nasıl cevap veriyorduysa bugün de öyle mi cevap veriyor?"
 *
 * Her (test, ortam) çifti için bir referans (baseline) yanıt tutulur:
 * - Regresyon kontrolü açık bir test o ortamda ilk kez GEÇTİĞİNDE yanıtı otomatik olarak referans olur.
 * - Sonraki her çalıştırmada yanıt referansla karşılaştırılır (bkz. JsonDiff). Kırıcı fark varsa test kalır.
 * - API bilerek değiştiyse kullanıcı yeni bir çalıştırmayı referans yapar (acceptRun) ya da referansı siler
 *   (delete; sonraki başarılı çalıştırma yeni referans olur).
 *
 * Referans "son başarılı çalıştırma" değil, sabittir. Öyle olsaydı bir regresyon yalnızca bir kez görünür,
 * sonraki çalıştırmada kendi kendine yeni referans olup kaybolurdu. Burada fark, biri bilerek kabul edene
 * kadar her çalıştırmada görünür.
 */
@Service
public class RegressionService {

    private final RegressionBaselineRepository baselineRepository;
    private final TestCaseService testCaseService;
    private final EnvironmentService environmentService;
    private final RunHistoryService runHistoryService;
    private final AuditService auditService;
    private final JsonMapper jsonMapper;

    public RegressionService(RegressionBaselineRepository baselineRepository, TestCaseService testCaseService,
                             EnvironmentService environmentService, RunHistoryService runHistoryService,
                             AuditService auditService, JsonMapper jsonMapper) {
        this.baselineRepository = baselineRepository;
        this.testCaseService = testCaseService;
        this.environmentService = environmentService;
        this.runHistoryService = runHistoryService;
        this.auditService = auditService;
        this.jsonMapper = jsonMapper;
    }

    /**
     * Test motoru (TestRunner) her çalıştırmadan sonra çağırır.
     *
     * @param exchange   gönderilen istek ve alınan yanıt (maskeli); istek gönderilemediyse null
     * @param testPassed doğrulamalar ve değişken çekme başarılı mı (referans yalnızca başarılı yanıttan alınır)
     * @return regresyon kontrolü kapalıysa null
     */
    @Transactional
    public RegressionResult check(TestCaseResponse testCase, Environment environment, ExchangeView exchange,
                                  boolean testPassed, Instant startedAt) {
        if (!testCase.regressionEnabled()) {
            return null;
        }
        if (exchange == null) {
            return RegressionResult.notCompared("İstek gönderilemediği için karşılaştırma yapılmadı");
        }
        if (exchange.bodyTruncated()) {
            return RegressionResult.notCompared(
                    "Yanıt gövdesi boyut sınırını aştığı için kesildi; karşılaştırma yapılmadı");
        }

        Optional<RegressionBaseline> baseline =
                baselineRepository.findByTestCaseIdAndEnvironmentId(testCase.id(), environment.getId());
        if (baseline.isEmpty()) {
            if (!testPassed) {
                return RegressionResult.notCompared("Bu ortamda henüz referans yanıt yok. Test geçtiğinde "
                        + "yanıtı referans olarak kaydedilecek.");
            }
            int inserted = baselineRepository.insertIfAbsent(testCase.id(), environment.getId(), exchange.status(),
                    exchange.contentType(), exchange.body(), startedAt);
            if (inserted == 1) {
                return new RegressionResult(RegressionStatus.BASELINE_CREATED,
                        "Bu ortamda referans yanıt yoktu; bu yanıt referans olarak kaydedildi. "
                                + "Sonraki çalıştırmalar bununla karşılaştırılacak.",
                        startedAt, null, List.of(), false);
            }
            // Aynı anda çalışan başka bir çalıştırma referansı bizden önce oluşturdu: onunla karşılaştır.
            baseline = baselineRepository.findByTestCaseIdAndEnvironmentId(testCase.id(), environment.getId());
            if (baseline.isEmpty()) {
                return RegressionResult.notCompared("Referans yanıt okunamadı");
            }
        }
        return compare(baseline.get(), testCase.regressionIgnorePaths(), exchange);
    }

    private RegressionResult compare(RegressionBaseline baseline, List<String> ignorePaths, ExchangeView exchange) {
        List<IgnorePath> ignores = ignorePaths.stream().map(IgnorePath::parse).toList();
        JsonDiff.Result diff = JsonDiff.compare(jsonMapper, ignores, baseline.getStatus(), baseline.getBody(),
                exchange.status(), exchange.body());

        long breaking = diff.differences().stream().filter(d -> d.type().isBreaking()).count();
        long added = diff.differences().size() - breaking;
        RegressionStatus status;
        String message;
        if (breaking > 0) {
            status = RegressionStatus.FAILED;
            message = "Referans yanıttan " + breaking + " kırıcı fark" + (diff.truncated() ? " (ve daha fazlası)" : "")
                    + " bulundu";
        } else {
            status = RegressionStatus.PASSED;
            message = added == 0
                    ? "Yanıt referansla aynı"
                    : "Kırıcı fark yok; " + added + " yeni alan eklenmiş";
        }
        return new RegressionResult(status, message, baseline.getCapturedAt(), baseline.getSourceRunId(),
                diff.differences(), diff.truncated());
    }

    @Transactional(readOnly = true)
    public List<BaselineResponse> list(Long projectId, Long testCaseId) {
        testCaseService.getTestCase(projectId, testCaseId); // yoksa 404
        return baselineRepository.findAllByTestCaseId(testCaseId).stream().map(BaselineResponse::from).toList();
    }

    /**
     * Geçmişteki bir çalıştırmanın yanıtını bu testin (o çalıştırmanın ortamındaki) referansı yapar.
     * API bilerek değiştiyse regresyonu "kabul etmek" böyle olur.
     */
    @Transactional
    public BaselineResponse acceptRun(Long projectId, Long testCaseId, Long runId) {
        TestCase testCase = testCaseService.getTestCase(projectId, testCaseId);
        if (runId == null) {
            throw new BadRequestException("Referans yapılacak çalıştırma (runId) zorunlu");
        }
        RunDetailResponse run = runHistoryService.findById(projectId, runId);
        if (run.summary().kind() != RunKind.TEST || !run.summary().targetId().equals(testCaseId)) {
            throw new BadRequestException("Çalıştırma #" + runId + " bu testin tek başına çalıştırılması değil. "
                    + "Senaryo/takım adımlarındaki yanıtlar için referansı silin; sonraki başarılı çalıştırma "
                    + "yeni referans olur.");
        }
        if (run.summary().environmentId() == null) {
            throw new BadRequestException("Çalıştırmanın ortamı silinmiş; referans yapılamaz");
        }
        JsonNode exchange = jsonMapper.readTree(run.result()).get("exchange");
        if (exchange == null || exchange.isNull()) {
            throw new BadRequestException("Bu çalıştırmada istek gönderilemedi; referans yapılacak yanıt yok");
        }
        if (exchange.path("bodyTruncated").asBoolean()) {
            throw new BadRequestException("Bu çalıştırmanın yanıt gövdesi kesilmiş; referans yapılamaz");
        }

        Environment environment = environmentService.getEnvironment(projectId, run.summary().environmentId());
        Optional<RegressionBaseline> existing =
                baselineRepository.findByTestCaseIdAndEnvironmentId(testCaseId, environment.getId());
        RegressionBaseline baseline = existing.orElseGet(() -> new RegressionBaseline(testCase, environment));
        baseline.replace(exchange.path("status").asInt(), textOrNull(exchange.get("contentType")),
                textOrNull(exchange.get("body")), runId, run.summary().startedAt());
        RegressionBaseline saved = baselineRepository.save(baseline);

        auditService.record(projectId, existing.isPresent() ? AuditAction.UPDATE : AuditAction.CREATE,
                AuditTargetType.REGRESSION_BASELINE, testCaseId, auditName(testCase, environment),
                "Referans yanıt: çalıştırma #" + runId);
        return BaselineResponse.from(saved);
    }

    /** Referansı siler; testin o ortamdaki bir sonraki başarılı çalıştırması yeni referans olur. */
    @Transactional
    public void delete(Long projectId, Long testCaseId, Long environmentId) {
        TestCase testCase = testCaseService.getTestCase(projectId, testCaseId);
        RegressionBaseline baseline = baselineRepository.findByTestCaseIdAndEnvironmentId(testCaseId, environmentId)
                .orElseThrow(() -> new NotFoundException("Bu ortam için referans yanıt yok: " + environmentId));
        baselineRepository.delete(baseline);
        auditService.record(projectId, AuditAction.DELETE, AuditTargetType.REGRESSION_BASELINE, testCaseId,
                auditName(testCase, baseline.getEnvironment()), null);
    }

    private static String auditName(TestCase testCase, Environment environment) {
        return testCase.getName() + " (" + environment.getName() + ")";
    }

    private static String textOrNull(JsonNode node) {
        return node == null || node.isNull() ? null : node.asString();
    }
}
