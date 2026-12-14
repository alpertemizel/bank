package com.demir.testhub.suite;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.Changes;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testcase.TestCaseService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Takım iş kuralları:
 * - Takım her zaman var olan bir projeye bağlıdır (proje yoksa 404).
 * - Bir projede aynı isimde iki takım olamaz (409).
 * - Her test aynı projenin olmalı (değilse 404) ve takımda bir kez geçmeli (değilse 400).
 * - Takımda kullanılan test silinemez (TestCaseService.delete → 409).
 * - Bir zamanlamada kullanılan takım silinemez (409).
 */
@Service
@Transactional
public class TestSuiteService {

    private final TestSuiteRepository testSuiteRepository;
    private final ProjectRepository projectRepository;
    private final TestCaseService testCaseService;
    private final AuditService auditService;

    public TestSuiteService(TestSuiteRepository testSuiteRepository, ProjectRepository projectRepository,
                            TestCaseService testCaseService, AuditService auditService) {
        this.testSuiteRepository = testSuiteRepository;
        this.projectRepository = projectRepository;
        this.testCaseService = testCaseService;
        this.auditService = auditService;
    }

    /** Takım ve testlerinin tam hali (çalıştırma motoru için). */
    public record Loaded(TestSuiteResponse suite, List<TestCaseResponse> testCases) {
    }

    @Transactional(readOnly = true)
    public List<TestSuiteResponse> findAll(Long projectId) {
        ensureProjectExists(projectId);
        List<TestSuite> suites = testSuiteRepository.findAllByProjectIdOrderByName(projectId);
        // Tüm takımların testlerini tek sorguda getir ("N+1" sorunu, bkz. ScenarioService.findAll).
        var allIds = new HashSet<Long>();
        suites.forEach(s -> allIds.addAll(s.getTestCaseIds()));
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(projectId, allIds);
        return suites.stream().map(s -> toResponse(s, testCases)).toList();
    }

    @Transactional(readOnly = true)
    public TestSuiteResponse findById(Long projectId, Long id) {
        return load(projectId, id).suite();
    }

    @Transactional(readOnly = true)
    public Loaded load(Long projectId, Long id) {
        TestSuite suite = getSuite(projectId, id);
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(projectId, suite.getTestCaseIds());
        return new Loaded(toResponse(suite, testCases),
                suite.getTestCaseIds().stream().map(testCases::get).toList());
    }

    public TestSuiteResponse create(Long projectId, TestSuiteRequest request) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new NotFoundException("Proje bulunamadı: " + projectId));
        String name = request.name().trim();
        if (testSuiteRepository.existsByProjectIdAndName(projectId, name)) {
            throw new ConflictException("Bu projede bu isimde bir takım zaten var: " + name);
        }
        TestSuite suite = new TestSuite(project);
        Map<Long, TestCaseResponse> testCases = apply(suite, projectId, name, request);
        TestSuite saved = testSuiteRepository.save(suite);
        auditService.record(projectId, AuditAction.CREATE, AuditTargetType.TEST_SUITE, saved.getId(), name,
                saved.getTestCaseIds().size() + " test");
        return toResponse(saved, testCases);
    }

    public TestSuiteResponse update(Long projectId, Long id, TestSuiteRequest request) {
        TestSuite suite = getSuite(projectId, id);
        String name = request.name().trim();
        if (testSuiteRepository.existsByProjectIdAndNameAndIdNot(projectId, name, id)) {
            throw new ConflictException("Bu projede bu isimde bir takım zaten var: " + name);
        }
        String oldName = suite.getName();
        // List.copyOf: apply() listeyi değiştirmeden önce eski halinin kopyası.
        List<Long> oldIds = List.copyOf(suite.getTestCaseIds());
        Map<Long, TestCaseResponse> testCases = apply(suite, projectId, name, request);
        String changes = new Changes()
                .add("Ad", oldName, name)
                .add("Test sırası", oldIds, suite.getTestCaseIds())
                .summary();
        auditService.record(projectId, AuditAction.UPDATE, AuditTargetType.TEST_SUITE, id, name, changes);
        return toResponse(testSuiteRepository.saveAndFlush(suite), testCases);
    }

    public void delete(Long projectId, Long id) {
        TestSuite suite = getSuite(projectId, id);
        // Zamanlamanın takımı sessizce kaybolmasın: kullanıcı önce zamanlamayı silmeli (bkz. V13__run_schedule.sql).
        if (testSuiteRepository.isUsedInSchedule(id)) {
            throw new ConflictException("Bu takım bir zamanlamada kullanılıyor. Önce zamanlamayı silin.");
        }
        testSuiteRepository.delete(suite);
        auditService.record(projectId, AuditAction.DELETE, AuditTargetType.TEST_SUITE, id, suite.getName(), null);
    }

    /** İsteği doğrulayıp entity'ye yazar; testleri de döner (yanıtı kurmak için). */
    private Map<Long, TestCaseResponse> apply(TestSuite suite, Long projectId, String name, TestSuiteRequest request) {
        // Set.add, eleman zaten varsa false döner: tekrar eden testi böyle yakalıyoruz.
        Set<Long> seen = new HashSet<>();
        for (Long testCaseId : request.testCaseIds()) {
            if (!seen.add(testCaseId)) {
                throw new BadRequestException("Bir test takımda yalnızca bir kez yer alabilir: " + testCaseId);
            }
        }
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(projectId, request.testCaseIds());
        for (Long testCaseId : request.testCaseIds()) {
            if (!testCases.containsKey(testCaseId)) {
                throw new NotFoundException("Test bulunamadı: " + testCaseId);
            }
        }
        suite.setName(name);
        suite.setDescription(blankToNull(request.description()));
        suite.setTestCaseIds(request.testCaseIds());
        return testCases;
    }

    private static TestSuiteResponse toResponse(TestSuite suite, Map<Long, TestCaseResponse> testCases) {
        List<TestSuiteResponse.Item> items = new ArrayList<>();
        List<Long> ids = suite.getTestCaseIds();
        for (int i = 0; i < ids.size(); i++) {
            TestCaseResponse testCase = testCases.get(ids.get(i));
            items.add(new TestSuiteResponse.Item(i + 1, testCase.id(), testCase.name(), testCase.method(), testCase.path()));
        }
        return new TestSuiteResponse(suite.getId(), suite.getProject().getId(), suite.getName(),
                suite.getDescription(), items, suite.getCreatedAt(), suite.getUpdatedAt());
    }

    private void ensureProjectExists(Long projectId) {
        if (!projectRepository.existsById(projectId)) {
            throw new NotFoundException("Proje bulunamadı: " + projectId);
        }
    }

    /** Takım bu projeye ait değilse de "bulunamadı" sayılır. */
    private TestSuite getSuite(Long projectId, Long id) {
        ensureProjectExists(projectId);
        return testSuiteRepository.findByIdAndProjectId(id, projectId)
                .orElseThrow(() -> new NotFoundException("Takım bulunamadı: " + id));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
