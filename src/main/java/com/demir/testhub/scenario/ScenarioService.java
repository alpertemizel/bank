package com.demir.testhub.scenario;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.Changes;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.dataset.DatasetRef;
import com.demir.testhub.dataset.DatasetRows;
import com.demir.testhub.dataset.DatasetService;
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
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Senaryo iş kuralları:
 * - Senaryo bir projeye ait değildir (V14); adımlar farklı projelerin testleri olabilir.
 * - Aynı isimde iki senaryo olamaz (409).
 * - Her adımın testi var olmalı (değilse 404). Aynı test birden fazla adımda olabilir.
 * - Senaryoda kullanılan test silinemez (TestCaseService.delete → 409); testleri senaryoda kullanılan
 *   proje de silinemez (ProjectService.delete → 409).
 * - Veri seti (V18): adımlar {{data.x}} kullanıyorsa senaryoya bu sütunları içeren bir veri seti bağlanmalı.
 *   Kaydederken de çalıştırırken de denetlenir: arada veri seti ya da test değişmiş olabilir.
 *
 * Denetim kaydında projeye bağlanmaz (projectId null): senaryo birden çok projeye ait olabilir.
 */
@Service
@Transactional
public class ScenarioService {

    private final ScenarioRepository scenarioRepository;
    private final TestCaseService testCaseService;
    private final DatasetService datasetService;
    private final ProjectNames projectNames;
    private final AuditService auditService;

    public ScenarioService(ScenarioRepository scenarioRepository, TestCaseService testCaseService,
                           DatasetService datasetService, ProjectNames projectNames, AuditService auditService) {
        this.scenarioRepository = scenarioRepository;
        this.testCaseService = testCaseService;
        this.datasetService = datasetService;
        this.projectNames = projectNames;
        this.auditService = auditService;
    }

    /**
     * Senaryo ve adımlarındaki testlerin tam hali (çalıştırma motoru için).
     *
     * @param dataset bağlı veri setinin satırları; bağlı değilse null
     */
    public record Loaded(ScenarioResponse scenario, List<TestCaseResponse> steps, DatasetRows dataset) {

        /** Adımlardaki projeler, ilk geçtikleri sırayla (her biri için bir ortam seçilecek). */
        public List<Long> projectIds() {
            return List.copyOf(new LinkedHashSet<>(steps.stream().map(TestCaseResponse::projectId).toList()));
        }

        /**
         * Başlangıç değişkenleri: önce senaryonun varsayılanları, üstüne verilenler (verilen kazanır).
         * Senaryonun dışarıdan istediği bir değişken yine de yoksa 400: yarıda "Tanımsız değişken" ile kalıp
         * geçmişe başarısız bir kayıt düşmesindense eksik baştan söylenir. Zamanlama kaydederken de kullanılır.
         *
         * Veri seti bağlıysa onun da çalışmaya hazır olduğu burada denetlenir (bkz. checkDataset).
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
            checkDataset(scenario.dataColumns(), dataset == null ? null : dataset.ref(), true);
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
        // Veri setleri de tek sorguda.
        Map<Long, DatasetRef> datasets = datasetService.refsByIds(
                scenarios.stream().map(Scenario::getDatasetId).filter(Objects::nonNull).distinct().toList());
        return scenarios.stream()
                .map(s -> toResponse(s, testCases, names, s.getDatasetId() == null ? null : datasets.get(s.getDatasetId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public ScenarioResponse findById(Long id) {
        return load(id).scenario();
    }

    @Transactional(readOnly = true)
    public Loaded load(Long id) {
        Scenario scenario = getScenario(id);
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(scenario.getTestCaseIds());
        DatasetRows dataset = scenario.getDatasetId() == null ? null : datasetService.rowsForRun(scenario.getDatasetId());
        return new Loaded(toResponse(scenario, testCases, namesOf(testCases), dataset == null ? null : dataset.ref()),
                scenario.getTestCaseIds().stream().map(testCases::get).toList(), dataset);
    }

    public ScenarioResponse create(ScenarioRequest request) {
        String name = request.name().trim();
        if (scenarioRepository.existsByName(name)) {
            throw new ConflictException("Bu isimde bir senaryo zaten var: " + name);
        }
        Scenario scenario = new Scenario();
        Applied applied = apply(scenario, name, request);
        Scenario saved = scenarioRepository.save(scenario);
        String details = saved.getTestCaseIds().size() + " adım"
                + (applied.dataset() == null ? "" : "; veri seti: " + applied.dataset().name());
        auditService.record(null, AuditAction.CREATE, AuditTargetType.SCENARIO, saved.getId(), name, details);
        return toResponse(saved, applied.testCases(), namesOf(applied.testCases()), applied.dataset());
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
        Long oldDatasetId = scenario.getDatasetId();
        Applied applied = apply(scenario, name, request);
        String changes = new Changes()
                .add("Ad", oldName, name)
                .add("Test sırası", oldIds, scenario.getTestCaseIds())
                // Değerler sır değil ama kısa kalsın diye denetim kaydına yalnızca adlar yazılır.
                .add("Varsayılan değişkenler", new TreeSet<>(oldDefaults.keySet()),
                        new TreeSet<>(scenario.getDefaultVariables().keySet()))
                .add("Veri seti", datasetLabel(oldDatasetId), datasetLabel(scenario.getDatasetId()))
                .summary();
        auditService.record(null, AuditAction.UPDATE, AuditTargetType.SCENARIO, id, name, changes);
        return toResponse(scenarioRepository.saveAndFlush(scenario), applied.testCases(),
                namesOf(applied.testCases()), applied.dataset());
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

    /** apply() sonucu: adımların testleri ve (bağlıysa) veri seti; yanıtı kurmak için. */
    private record Applied(Map<Long, TestCaseResponse> testCases, DatasetRef dataset) {
    }

    /** İsteği doğrulayıp entity'ye yazar. */
    private Applied apply(Scenario scenario, String name, ScenarioRequest request) {
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(request.testCaseIds());
        for (Long testCaseId : request.testCaseIds()) {
            if (!testCases.containsKey(testCaseId)) {
                throw new NotFoundException("Test bulunamadı: " + testCaseId);
            }
        }
        List<TestCaseResponse> steps = request.testCaseIds().stream().map(testCases::get).toList();
        DatasetRef dataset = null;
        if (request.datasetId() != null) {
            dataset = datasetService.refsByIds(List.of(request.datasetId())).get(request.datasetId());
            if (dataset == null) {
                throw new NotFoundException("Veri seti bulunamadı: " + request.datasetId());
            }
        }
        // Kaydederken boş veri seti kabul (satırlar sonra eklenebilir); çalıştırırken değil.
        checkDataset(InputVariables.dataColumns(steps), dataset, false);

        scenario.setName(name);
        scenario.setDescription(blankToNull(request.description()));
        scenario.setTestCaseIds(request.testCaseIds());
        scenario.setDefaultVariables(Variables.checkDefaults(request.defaultVariables()));
        scenario.setDatasetId(request.datasetId());
        InputVariables.requireDefaults(InputVariables.ofScenario(steps), scenario.getDefaultVariables(), "Senaryonun");
        return new Applied(testCases, dataset);
    }

    /**
     * Adımların {{data.x}} ile istediği sütunlar veri setinde var mı?
     *
     * @param columns      adımların kullandığı sütunlar
     * @param dataset      bağlı veri seti, yoksa null
     * @param requireRows  çalıştırmadan önce: veri setinde en az bir satır olmalı
     */
    static void checkDataset(List<String> columns, DatasetRef dataset, boolean requireRows) {
        if (dataset == null) {
            if (!columns.isEmpty()) {
                throw new BadRequestException("Adımlar veri seti değişkeni kullanıyor ("
                        + placeholders(columns) + "). Senaryoya bu sütunları içeren bir veri seti bağlayın.");
            }
            return;
        }
        List<String> missing = columns.stream().filter(c -> !dataset.columns().contains(c)).toList();
        if (!missing.isEmpty()) {
            throw new BadRequestException("'" + dataset.name() + "' veri setinde şu sütunlar yok: "
                    + String.join(", ", missing) + ". Adımlar bunları " + placeholders(missing) + " olarak kullanıyor.");
        }
        if (requireRows && dataset.rowCount() == 0) {
            throw new BadRequestException("'" + dataset.name() + "' veri seti boş. Çalıştırmak için en az bir satır ekleyin.");
        }
    }

    private static String placeholders(List<String> columns) {
        return String.join(", ", columns.stream().map(c -> "{{" + Variables.DATA_PREFIX + c + "}}").toList());
    }

    /** Denetim kaydı için veri setinin adı; id'nin kendisi okuyana bir şey söylemez. */
    private String datasetLabel(Long datasetId) {
        if (datasetId == null) {
            return "yok";
        }
        DatasetRef ref = datasetService.refsByIds(List.of(datasetId)).get(datasetId);
        return ref == null ? "#" + datasetId : ref.name();
    }

    private Map<Long, String> namesOf(Map<Long, TestCaseResponse> testCases) {
        return projectNames.of(testCases.values().stream().map(TestCaseResponse::projectId).toList());
    }

    private static ScenarioResponse toResponse(Scenario scenario, Map<Long, TestCaseResponse> testCases,
                                               Map<Long, String> projectNames, DatasetRef dataset) {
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
        List<TestCaseResponse> stepTests = ids.stream().map(testCases::get).toList();
        return new ScenarioResponse(scenario.getId(), scenario.getName(), scenario.getDescription(), projects, steps,
                // TreeMap: JSONB anahtar sırasını korumaz; ekrana hep ada göre sıralı gitsin.
                new TreeMap<>(scenario.getDefaultVariables()), InputVariables.ofScenario(stepTests), dataset,
                InputVariables.dataColumns(stepTests), scenario.getCreatedAt(), scenario.getUpdatedAt());
    }

    private Scenario getScenario(Long id) {
        return scenarioRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Senaryo bulunamadı: " + id));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
