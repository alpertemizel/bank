package com.demir.testhub.scenario;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.Changes;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.project.ProjectNames;
import com.demir.testhub.project.ProjectRef;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testcase.TestCaseService;
import com.demir.testhub.testcase.InputVariables;
import com.demir.testhub.testcase.Variables;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Senaryo iş kuralları:
 * - Senaryo bir projeye ait değildir (V14); adımlar farklı projelerin testleri olabilir.
 * - Aynı isimde iki senaryo olamaz (409).
 * - Her adımın testi var olmalı (değilse 404). Aynı test birden fazla adımda olabilir.
 * - Senaryoda kullanılan test silinemez (TestCaseService.delete → 409); testleri senaryoda kullanılan
 *   proje de silinemez (ProjectService.delete → 409).
 *
 * Denetim kaydında projeye bağlanmaz (projectId null): senaryo birden çok projeye ait olabilir.
 */
@Service
@Transactional
public class ScenarioService {

    private final ScenarioRepository scenarioRepository;
    private final TestCaseService testCaseService;
    private final ProjectNames projectNames;
    private final AuditService auditService;

    public ScenarioService(ScenarioRepository scenarioRepository, TestCaseService testCaseService,
                           ProjectNames projectNames, AuditService auditService) {
        this.scenarioRepository = scenarioRepository;
        this.testCaseService = testCaseService;
        this.projectNames = projectNames;
        this.auditService = auditService;
    }

    /** Senaryo ve adımlarındaki testlerin tam hali (çalıştırma motoru için). */
    public record Loaded(ScenarioResponse scenario, List<TestCaseResponse> steps) {

        /** Adımlardaki projeler, ilk geçtikleri sırayla (her biri için bir ortam seçilecek). */
        public List<Long> projectIds() {
            return List.copyOf(new LinkedHashSet<>(steps.stream().map(TestCaseResponse::projectId).toList()));
        }

        /**
         * Başlangıç değişkenleri: önce senaryonun varsayılanları, üstüne verilenler (verilen kazanır).
         * Senaryonun dışarıdan istediği bir değişken yine de yoksa 400: yarıda "Tanımsız değişken" ile kalıp
         * geçmişe başarısız bir kayıt düşmesindense eksik baştan söylenir. Zamanlama kaydederken de kullanılır.
         *
         * @param context hata mesajının başı, ör. "Eksik başlangıç değişkeni"
         */
        public Map<String, String> startingVariables(Map<String, String> given, String context) {
            Map<String, String> variables = new LinkedHashMap<>(scenario.defaultVariables());
            variables.putAll(given);
            List<String> missing = InputVariables.missing(scenario.inputVariables(), variables);
            if (!missing.isEmpty()) {
                throw new BadRequestException(context + ": " + String.join(", ", missing));
            }
            return variables;
        }
    }

    @Transactional(readOnly = true)
    public List<ScenarioResponse> findAll() {
        List<Scenario> scenarios = scenarioRepository.findAllByOrderByName();
        // Tüm senaryoların testlerini TEK sorguda getir; her senaryo için ayrı sorgu atmayalım ("N+1" sorunu).
        var allIds = new HashSet<Long>();
        scenarios.forEach(s -> allIds.addAll(s.getTestCaseIds()));
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(allIds);
        Map<Long, String> names = projectNames.of(testCases.values().stream().map(TestCaseResponse::projectId).toList());
        return scenarios.stream().map(s -> toResponse(s, testCases, names)).toList();
    }

    @Transactional(readOnly = true)
    public ScenarioResponse findById(Long id) {
        return load(id).scenario();
    }

    @Transactional(readOnly = true)
    public Loaded load(Long id) {
        Scenario scenario = getScenario(id);
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(scenario.getTestCaseIds());
        return new Loaded(toResponse(scenario, testCases, namesOf(testCases)),
                scenario.getTestCaseIds().stream().map(testCases::get).toList());
    }

    public ScenarioResponse create(ScenarioRequest request) {
        String name = request.name().trim();
        if (scenarioRepository.existsByName(name)) {
            throw new ConflictException("Bu isimde bir senaryo zaten var: " + name);
        }
        Scenario scenario = new Scenario();
        Map<Long, TestCaseResponse> testCases = apply(scenario, name, request);
        Scenario saved = scenarioRepository.save(scenario);
        auditService.record(null, AuditAction.CREATE, AuditTargetType.SCENARIO, saved.getId(), name,
                saved.getTestCaseIds().size() + " adım");
        return toResponse(saved, testCases, namesOf(testCases));
    }

    public ScenarioResponse update(Long id, ScenarioRequest request) {
        Scenario scenario = getScenario(id);
        String name = request.name().trim();
        if (scenarioRepository.existsByNameAndIdNot(name, id)) {
            throw new ConflictException("Bu isimde bir senaryo zaten var: " + name);
        }
        String oldName = scenario.getName();
        // List.copyOf: apply() listeyi değiştirmeden önce eski halinin kopyası.
        List<Long> oldIds = List.copyOf(scenario.getTestCaseIds());
        Map<String, String> oldDefaults = Map.copyOf(scenario.getDefaultVariables());
        Map<Long, TestCaseResponse> testCases = apply(scenario, name, request);
        String changes = new Changes()
                .add("Ad", oldName, name)
                .add("Test sırası", oldIds, scenario.getTestCaseIds())
                // Değerler sır değil ama kısa kalsın diye denetim kaydına yalnızca adlar yazılır.
                .add("Varsayılan değişkenler", new TreeSet<>(oldDefaults.keySet()),
                        new TreeSet<>(scenario.getDefaultVariables().keySet()))
                .summary();
        auditService.record(null, AuditAction.UPDATE, AuditTargetType.SCENARIO, id, name, changes);
        return toResponse(scenarioRepository.saveAndFlush(scenario), testCases, namesOf(testCases));
    }

    public void delete(Long id) {
        Scenario scenario = getScenario(id);
        // Zamanlamanın senaryosu sessizce kaybolmasın: kullanıcı önce zamanlamayı silmeli.
        if (scenarioRepository.isUsedInSchedule(id)) {
            throw new ConflictException("Bu senaryo bir zamanlamada kullanılıyor. Önce zamanlamayı silin.");
        }
        scenarioRepository.delete(scenario);
        auditService.record(null, AuditAction.DELETE, AuditTargetType.SCENARIO, id, scenario.getName(), null);
    }

    /** İsteği doğrulayıp entity'ye yazar; adımların testlerini de döner (yanıtı kurmak için). */
    private Map<Long, TestCaseResponse> apply(Scenario scenario, String name, ScenarioRequest request) {
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(request.testCaseIds());
        for (Long testCaseId : request.testCaseIds()) {
            if (!testCases.containsKey(testCaseId)) {
                throw new NotFoundException("Test bulunamadı: " + testCaseId);
            }
        }
        scenario.setName(name);
        scenario.setDescription(blankToNull(request.description()));
        scenario.setTestCaseIds(request.testCaseIds());
        scenario.setDefaultVariables(Variables.checkDefaults(request.defaultVariables()));
        InputVariables.requireDefaults(InputVariables.ofScenario(request.testCaseIds().stream().map(testCases::get).toList()),
                scenario.getDefaultVariables(), "Senaryonun");
        return testCases;
    }

    private Map<Long, String> namesOf(Map<Long, TestCaseResponse> testCases) {
        return projectNames.of(testCases.values().stream().map(TestCaseResponse::projectId).toList());
    }

    private static ScenarioResponse toResponse(Scenario scenario, Map<Long, TestCaseResponse> testCases,
                                               Map<Long, String> projectNames) {
        List<ScenarioResponse.Step> steps = new ArrayList<>();
        // LinkedHashSet: tekrar etmeyen ve eklenme sırasını koruyan küme; projeler adımlardaki sırayla listelenir.
        var projectIds = new LinkedHashSet<Long>();
        List<Long> ids = scenario.getTestCaseIds();
        for (int i = 0; i < ids.size(); i++) {
            TestCaseResponse testCase = testCases.get(ids.get(i));
            projectIds.add(testCase.projectId());
            steps.add(new ScenarioResponse.Step(i + 1, testCase.id(), testCase.name(), testCase.method(),
                    testCase.path(), testCase.projectId(), projectNames.get(testCase.projectId())));
        }
        List<ProjectRef> projects = projectIds.stream()
                .map(pid -> new ProjectRef(pid, projectNames.get(pid)))
                .toList();
        List<String> inputs = InputVariables.ofScenario(ids.stream().map(testCases::get).toList());
        return new ScenarioResponse(scenario.getId(), scenario.getName(), scenario.getDescription(), projects, steps,
                // TreeMap: JSONB anahtar sırasını korumaz; ekrana hep ada göre sıralı gitsin.
                new TreeMap<>(scenario.getDefaultVariables()), inputs, scenario.getCreatedAt(), scenario.getUpdatedAt());
    }

    private Scenario getScenario(Long id) {
        return scenarioRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Senaryo bulunamadı: " + id));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
