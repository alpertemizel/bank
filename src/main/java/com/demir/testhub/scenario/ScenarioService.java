package com.demir.testhub.scenario;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.Changes;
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

/**
 * Senaryo iş kuralları:
 * - Senaryo her zaman var olan bir projeye bağlıdır (proje yoksa 404).
 * - Bir projede aynı isimde iki senaryo olamaz (409).
 * - Her adımın testi aynı projenin olmalı (değilse 404). Aynı test birden fazla adımda olabilir.
 * - Senaryoda kullanılan test silinemez (TestCaseService.delete → 409).
 */
@Service
@Transactional
public class ScenarioService {

    private final ScenarioRepository scenarioRepository;
    private final ProjectRepository projectRepository;
    private final TestCaseService testCaseService;
    private final AuditService auditService;

    public ScenarioService(ScenarioRepository scenarioRepository, ProjectRepository projectRepository,
                           TestCaseService testCaseService, AuditService auditService) {
        this.scenarioRepository = scenarioRepository;
        this.projectRepository = projectRepository;
        this.testCaseService = testCaseService;
        this.auditService = auditService;
    }

    /** Senaryo ve adımlarındaki testlerin tam hali (çalıştırma motoru için). */
    public record Loaded(ScenarioResponse scenario, List<TestCaseResponse> steps) {
    }

    @Transactional(readOnly = true)
    public List<ScenarioResponse> findAll(Long projectId) {
        ensureProjectExists(projectId);
        List<Scenario> scenarios = scenarioRepository.findAllByProjectIdOrderByName(projectId);
        // Tüm senaryoların testlerini TEK sorguda getir; her senaryo için ayrı sorgu atmayalım ("N+1" sorunu).
        var allIds = new HashSet<Long>();
        scenarios.forEach(s -> allIds.addAll(s.getTestCaseIds()));
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(projectId, allIds);
        return scenarios.stream().map(s -> toResponse(s, testCases)).toList();
    }

    @Transactional(readOnly = true)
    public ScenarioResponse findById(Long projectId, Long id) {
        return load(projectId, id).scenario();
    }

    @Transactional(readOnly = true)
    public Loaded load(Long projectId, Long id) {
        Scenario scenario = getScenario(projectId, id);
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(projectId, scenario.getTestCaseIds());
        return new Loaded(toResponse(scenario, testCases),
                scenario.getTestCaseIds().stream().map(testCases::get).toList());
    }

    public ScenarioResponse create(Long projectId, ScenarioRequest request) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new NotFoundException("Proje bulunamadı: " + projectId));
        String name = request.name().trim();
        if (scenarioRepository.existsByProjectIdAndName(projectId, name)) {
            throw new ConflictException("Bu projede bu isimde bir senaryo zaten var: " + name);
        }
        Scenario scenario = new Scenario(project);
        Map<Long, TestCaseResponse> testCases = apply(scenario, projectId, name, request);
        Scenario saved = scenarioRepository.save(scenario);
        auditService.record(projectId, AuditAction.CREATE, AuditTargetType.SCENARIO, saved.getId(), name,
                saved.getTestCaseIds().size() + " test");
        return toResponse(saved, testCases);
    }

    public ScenarioResponse update(Long projectId, Long id, ScenarioRequest request) {
        Scenario scenario = getScenario(projectId, id);
        String name = request.name().trim();
        if (scenarioRepository.existsByProjectIdAndNameAndIdNot(projectId, name, id)) {
            throw new ConflictException("Bu projede bu isimde bir senaryo zaten var: " + name);
        }
        String oldName = scenario.getName();
        // List.copyOf: apply() listeyi değiştirmeden önce eski halinin kopyası.
        List<Long> oldIds = List.copyOf(scenario.getTestCaseIds());
        Map<Long, TestCaseResponse> testCases = apply(scenario, projectId, name, request);
        String changes = new Changes()
                .add("Ad", oldName, name)
                .add("Test sırası", oldIds, scenario.getTestCaseIds())
                .summary();
        auditService.record(projectId, AuditAction.UPDATE, AuditTargetType.SCENARIO, id, name, changes);
        return toResponse(scenarioRepository.saveAndFlush(scenario), testCases);
    }

    public void delete(Long projectId, Long id) {
        Scenario scenario = getScenario(projectId, id);
        scenarioRepository.delete(scenario);
        auditService.record(projectId, AuditAction.DELETE, AuditTargetType.SCENARIO, id, scenario.getName(), null);
    }

    /** İsteği doğrulayıp entity'ye yazar; adımların testlerini de döner (yanıtı kurmak için). */
    private Map<Long, TestCaseResponse> apply(Scenario scenario, Long projectId, String name, ScenarioRequest request) {
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(projectId, request.testCaseIds());
        for (Long testCaseId : request.testCaseIds()) {
            if (!testCases.containsKey(testCaseId)) {
                throw new NotFoundException("Test bulunamadı: " + testCaseId);
            }
        }
        scenario.setName(name);
        scenario.setDescription(blankToNull(request.description()));
        scenario.setTestCaseIds(request.testCaseIds());
        return testCases;
    }

    private static ScenarioResponse toResponse(Scenario scenario, Map<Long, TestCaseResponse> testCases) {
        List<ScenarioResponse.Step> steps = new ArrayList<>();
        List<Long> ids = scenario.getTestCaseIds();
        for (int i = 0; i < ids.size(); i++) {
            TestCaseResponse testCase = testCases.get(ids.get(i));
            steps.add(new ScenarioResponse.Step(i + 1, testCase.id(), testCase.name(), testCase.method(), testCase.path()));
        }
        return new ScenarioResponse(scenario.getId(), scenario.getProject().getId(), scenario.getName(),
                scenario.getDescription(), steps, scenario.getCreatedAt(), scenario.getUpdatedAt());
    }

    private void ensureProjectExists(Long projectId) {
        if (!projectRepository.existsById(projectId)) {
            throw new NotFoundException("Proje bulunamadı: " + projectId);
        }
    }

    /** Senaryo bu projeye ait değilse de "bulunamadı" sayılır. */
    private Scenario getScenario(Long projectId, Long id) {
        ensureProjectExists(projectId);
        return scenarioRepository.findByIdAndProjectId(id, projectId)
                .orElseThrow(() -> new NotFoundException("Senaryo bulunamadı: " + id));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
