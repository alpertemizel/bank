package com.demir.testhub.testcase;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.Changes;
import com.demir.testhub.apispec.ApiEndpoint;
import com.demir.testhub.apispec.ApiEndpointRepository;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.outbound.HttpHeader;
import com.demir.testhub.outbound.RequestRules;
import com.demir.testhub.outbound.RetryPolicy;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Test case iş kuralları:
 * - Test her zaman var olan bir projeye bağlıdır (proje yoksa 404).
 * - Bir projede aynı isimde iki test olamaz (409).
 * - İstek, API Explorer ile aynı kurallardan geçer (RequestRules): geçerli method, '/' ile başlayan path,
 *   path'teki her {degisken} için değer, geçerli başlıklar. GET/HEAD'de gövde olmaz.
 * - Authorization/Cookie başlıkları kaydedilmez: sırlar düz metin saklanmasın, ortamda şifreli dursun.
 * - Bağlanan endpoint aynı projenin olmalı (değilse 404).
 * - Doğrulama ve değişken çekme kuralları kaydederken denetlenir (AssertionRules).
 * - Regresyonda yok sayılacak alan yolları kaydederken denetlenir (IgnorePath).
 * - Senaryoda ya da takımda kullanılan test silinemez (409).
 */
@Service
@Transactional
public class TestCaseService {

    private final TestCaseRepository testCaseRepository;
    private final ProjectRepository projectRepository;
    private final ApiEndpointRepository apiEndpointRepository;
    private final AuditService auditService;

    public TestCaseService(TestCaseRepository testCaseRepository, ProjectRepository projectRepository,
                           ApiEndpointRepository apiEndpointRepository, AuditService auditService) {
        this.testCaseRepository = testCaseRepository;
        this.projectRepository = projectRepository;
        this.apiEndpointRepository = apiEndpointRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<TestCaseResponse> findAll(Long projectId) {
        ensureProjectExists(projectId);
        return testCaseRepository.findAllByProjectIdOrderByName(projectId).stream()
                .map(TestCaseResponse::from)
                .toList();
    }

    /**
     * Verilen id'lerdeki testleri "id → test" eşlemesi olarak döner (senaryo ve takım adımları için).
     * Testler farklı projelerden olabilir (V14). Var olmayan id'ler sonuçta yer almaz; bunu kontrol etmek
     * çağıranın işi.
     */
    @Transactional(readOnly = true)
    public Map<Long, TestCaseResponse> findAllByIds(Collection<Long> ids) {
        return testCaseRepository.findAllById(ids).stream()
                .map(TestCaseResponse::from)
                .collect(Collectors.toMap(TestCaseResponse::id, Function.identity()));
    }

    @Transactional(readOnly = true)
    public TestCaseResponse findById(Long projectId, Long id) {
        return TestCaseResponse.from(getTestCase(projectId, id));
    }

    public TestCaseResponse create(Long projectId, TestCaseRequest request) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new NotFoundException("API bulunamadı: " + projectId));
        String name = request.name().trim();
        if (testCaseRepository.existsByProjectIdAndName(projectId, name)) {
            throw new ConflictException("Bu API'de bu isimde bir test zaten var: " + name);
        }
        TestCase testCase = new TestCase(project);
        apply(testCase, projectId, name, request);
        TestCase saved = testCaseRepository.save(testCase);
        auditService.record(projectId, AuditAction.CREATE, AuditTargetType.TEST_CASE, saved.getId(), name,
                saved.getHttpMethod() + " " + saved.getPath());
        return TestCaseResponse.from(saved);
    }

    public TestCaseResponse update(Long projectId, Long id, TestCaseRequest request) {
        TestCase testCase = getTestCase(projectId, id);
        String name = request.name().trim();
        if (testCaseRepository.existsByProjectIdAndNameAndIdNot(projectId, name, id)) {
            throw new ConflictException("Bu API'de bu isimde bir test zaten var: " + name);
        }
        String oldName = testCase.getName();
        String oldRequest = testCase.getHttpMethod() + " " + testCase.getPath();
        int oldRetries = testCase.getRetryAttempts();
        apply(testCase, projectId, name, request);
        // Başlık, gövde ve doğrulamaların ayrıntısı kayda girmez (uzun olabilir, gövdede hassas veri olabilir);
        // ad ve istek satırı yeter.
        String changes = new Changes()
                .add("Ad", oldName, name)
                .add("İstek", oldRequest, testCase.getHttpMethod() + " " + testCase.getPath())
                .add("Tekrar deneme", oldRetries, testCase.getRetryAttempts())
                .summaryOr("Ad ve istek satırı aynı; başlık, gövde ya da doğrulamalar güncellendi");
        auditService.record(projectId, AuditAction.UPDATE, AuditTargetType.TEST_CASE, id, name, changes);
        // saveAndFlush: updatedAt'in yanıtta güncel görünmesi için değişikliği hemen veritabanına yaz.
        return TestCaseResponse.from(testCaseRepository.saveAndFlush(testCase));
    }

    public void delete(Long projectId, Long id) {
        TestCase testCase = getTestCase(projectId, id);
        // Senaryoda kullanılan test silinirse senaryo sessizce bir adım kaybederdi (bkz. V6__scenario.sql).
        if (testCaseRepository.isUsedInScenario(id)) {
            throw new ConflictException("Bu test bir senaryoda kullanılıyor. Önce senaryodan çıkarın.");
        }
        // Takım için de aynı kural (bkz. V7__test_suite.sql).
        if (testCaseRepository.isUsedInSuite(id)) {
            throw new ConflictException("Bu test bir test setinde kullanılıyor. Önce test setinden çıkarın.");
        }
        testCaseRepository.delete(testCase);
        auditService.record(projectId, AuditAction.DELETE, AuditTargetType.TEST_CASE, id, testCase.getName(), null);
    }

    /** İsteği doğrulayıp entity'ye yazar. create ve update aynı kuralları kullansın diye tek yerde. */
    private void apply(TestCase testCase, Long projectId, String name, TestCaseRequest request) {
        String method = RequestRules.normalizeMethod(request.method());
        String path = RequestRules.normalizePath(request.path());
        List<HttpHeader> headers = RequestRules.normalizeHeaders(request.headers());
        // "Authorization: Bearer {{accessToken}}" kaydedilebilir: düz metin sır yok, token çalıştırırken
        // değişkenden gelir. Sabit değerli kimlik başlıkları yine reddedilir.
        RequestRules.rejectSecretHeaders(headers.stream().filter(h -> !Variables.isPlaceholderOnly(h.value())).toList());

        testCase.setName(name);
        testCase.setDescription(blankToNull(request.description()));
        testCase.setApiEndpoint(findEndpoint(projectId, request.apiEndpointId()));
        testCase.setHttpMethod(method);
        testCase.setPath(path);
        // Yalnızca path'te geçen değişkenler saklanır; eksik olan varsa 400.
        testCase.setPathParams(RequestRules.pathVariables(path, request.pathParams()));
        testCase.setQueryParams(RequestRules.normalizeQueryParams(request.queryParams()));
        testCase.setHeaders(headers);
        testCase.setBody(RequestRules.normalizeBody(method, request.body()));
        testCase.setAssertions(AssertionRules.normalizeAssertions(request.assertions()));
        testCase.setExtractions(AssertionRules.normalizeExtractions(request.extractions()));
        testCase.setRegressionEnabled(Boolean.TRUE.equals(request.regressionEnabled()));
        testCase.setRegressionIgnorePaths(IgnorePath.normalize(request.regressionIgnorePaths()));
        testCase.setRetryAttempts(RetryPolicy.checkRetryAttempts(method, request.retryAttempts()));
        // Senaryoda "Sorgula" adımıyla tekrar tekrar gönderilen test, veriyi değiştiren bir yönteme çevrilemez:
        // senaryo bir sonraki çalıştırmada her sorguda yeni bir kayıt oluştururdu. (Yeni testin id'si henüz yok.)
        if (testCase.getId() != null && !RetryPolicy.isSafe(method)
                && testCaseRepository.isUsedInPollStep(testCase.getId())) {
            throw new ConflictException("Bu test bir senaryoda 'Sorgula' adımıyla tekrar tekrar gönderiliyor; "
                    + "yöntemi GET, HEAD ya da OPTIONS olmalı. " + method + " yapmak için önce senaryodaki adımı "
                    + "normal test adımına çevirin.");
        }
        checkPlaceholders(testCase);
    }

    /** Değer alanlarındaki {{...}} yer tutucuları geçerli mi (bilinmeyen kapsam, fonksiyon...)? Değilse 400. */
    private static void checkPlaceholders(TestCase testCase) {
        testCase.getPathParams().forEach((name, value) -> Variables.checkPlaceholders(value, "Path parametresi " + name));
        testCase.getQueryParams().forEach(q -> Variables.checkPlaceholders(q.value(), "Query parametresi " + q.name()));
        testCase.getHeaders().forEach(h -> Variables.checkPlaceholders(h.value(), "Başlık " + h.name()));
        Variables.checkPlaceholders(testCase.getBody(), "Gövde");
        testCase.getAssertions().forEach(a -> Variables.checkPlaceholders(a.expected(), "Doğrulama (" + a.type() + ")"));
    }

    private ApiEndpoint findEndpoint(Long projectId, Long endpointId) {
        if (endpointId == null) {
            return null;
        }
        return apiEndpointRepository.findByIdAndApiSpecProjectId(endpointId, projectId)
                .orElseThrow(() -> new NotFoundException("Endpoint bulunamadı: " + endpointId));
    }

    private void ensureProjectExists(Long projectId) {
        if (!projectRepository.existsById(projectId)) {
            throw new NotFoundException("API bulunamadı: " + projectId);
        }
    }

    /** Test bu projeye ait değilse de "bulunamadı" sayılır. Test motoru da kullanacak. */
    public TestCase getTestCase(Long projectId, Long id) {
        ensureProjectExists(projectId);
        return testCaseRepository.findByIdAndProjectId(id, projectId)
                .orElseThrow(() -> new NotFoundException("Test bulunamadı: " + id));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
