package com.demir.testhub.suite;

import com.demir.testhub.access.AccessService;
import com.demir.testhub.access.Permission;
import com.demir.testhub.access.ProjectScope;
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
import com.demir.testhub.testcase.InputVariables;
import com.demir.testhub.testcase.TestCaseService;
import com.demir.testhub.testcase.Variables;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Takım iş kuralları:
 * - Takım bir projeye ait değildir (V14); farklı projelerin testlerini içerebilir.
 * - Aynı isimde iki takım olamaz (409).
 * - Her test var olmalı (değilse 404) ve takımda bir kez geçmeli (değilse 400).
 * - Takımda kullanılan test silinemez (TestCaseService.delete → 409).
 * - Bir zamanlamada kullanılan takım silinemez (409).
 * - Testlerin dışarıdan istediği (sır olmayan) her değişkenin varsayılanı olmalı (400): takım tek tıkla çalışır.
 */
@Service
@Transactional
public class TestSuiteService {

    private final TestSuiteRepository testSuiteRepository;
    private final TestCaseService testCaseService;
    private final ProjectNames projectNames;
    private final AuditService auditService;
    private final AccessService accessService;

    public TestSuiteService(TestSuiteRepository testSuiteRepository, TestCaseService testCaseService,
                            ProjectNames projectNames, AuditService auditService, AccessService accessService) {
        this.testSuiteRepository = testSuiteRepository;
        this.testCaseService = testCaseService;
        this.projectNames = projectNames;
        this.auditService = auditService;
        this.accessService = accessService;
    }

    /** Takım ve testlerinin tam hali (çalıştırma motoru için). */
    public record Loaded(TestSuiteResponse suite, List<TestCaseResponse> testCases) {

        /** Testlerdeki projeler, ilk geçtikleri sırayla (her biri için bir ortam seçilecek). */
        public List<Long> projectIds() {
            return List.copyOf(new LinkedHashSet<>(testCases.stream().map(TestCaseResponse::projectId).toList()));
        }

        /** Yalnızca verilen testler, takımdaki sırayla (kalanları yeniden çalıştırmak için, Faz 6b). */
        public Loaded only(Collection<Long> testCaseIds) {
            return new Loaded(suite, testCases.stream().filter(t -> testCaseIds.contains(t.id())).toList());
        }

        /**
         * Testlerin başlayacağı değişkenler: önce takımın varsayılanları, üstüne verilenler (verilen kazanır).
         * Takımın dışarıdan istediği bir değişken yine de yoksa 400: takım hiç başlamaz, eksik baştan söylenir.
         * Elle çalıştırma ve zamanlama (hem kaydederken hem çalışırken) aynı kuralı kullanır.
         *
         * @param context hata mesajının başı, ör. "Eksik başlangıç değişkeni"
         */
        public Map<String, String> startingVariables(Map<String, String> given, String context) {
            Map<String, String> variables = new LinkedHashMap<>(suite.defaultVariables());
            variables.putAll(given);
            // Çalışacak testlerden hesaplanır (suite.inputVariables değil): yalnızca bir kısmı çalışıyorsa diğer
            // testlerin istediği bir sır (ör. token) boşuna sorulmasın.
            List<String> missing = InputVariables.missing(InputVariables.ofSuite(testCases), variables);
            if (!missing.isEmpty()) {
                throw new BadRequestException(context + ": " + String.join(", ", missing));
            }
            return variables;
        }
    }

    /** Yalnızca kullanıcının, dokunduğu TÜM API'leri görebildiği setler. */
    @Transactional(readOnly = true)
    public List<TestSuiteResponse> findAll() {
        ProjectScope visible = accessService.visibleProjects();
        List<TestSuite> suites = testSuiteRepository.findAllByOrderByName();
        // Tüm takımların testlerini tek sorguda getir ("N+1" sorunu, bkz. ScenarioService.findAll).
        var allIds = new HashSet<Long>();
        suites.forEach(s -> allIds.addAll(s.getTestCaseIds()));
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(allIds);
        Map<Long, String> names = namesOf(testCases);
        return suites.stream()
                .map(s -> toResponse(s, testCases, names))
                .filter(s -> visible.covers(s.projects().stream().map(ProjectRef::id).toList()))
                .toList();
    }

    @Transactional(readOnly = true)
    public TestSuiteResponse findById(Long id) {
        return load(id).suite();
    }

    @Transactional(readOnly = true)
    public Loaded load(Long id) {
        TestSuite suite = getSuite(id);
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(suite.getTestCaseIds());
        return new Loaded(toResponse(suite, testCases, namesOf(testCases)),
                suite.getTestCaseIds().stream().map(testCases::get).toList());
    }

    public TestSuiteResponse create(TestSuiteRequest request) {
        String name = request.name().trim();
        if (testSuiteRepository.existsByName(name)) {
            throw new ConflictException("Bu isimde bir test seti zaten var: " + name);
        }
        TestSuite suite = new TestSuite();
        Map<Long, TestCaseResponse> testCases = apply(suite, name, request);
        TestSuite saved = testSuiteRepository.save(suite);
        auditService.record(null, AuditAction.CREATE, AuditTargetType.TEST_SUITE, saved.getId(), name,
                saved.getTestCaseIds().size() + " test");
        return toResponse(saved, testCases, namesOf(testCases));
    }

    public TestSuiteResponse update(Long id, TestSuiteRequest request) {
        TestSuite suite = getSuite(id);
        String name = request.name().trim();
        if (testSuiteRepository.existsByNameAndIdNot(name, id)) {
            throw new ConflictException("Bu isimde bir test seti zaten var: " + name);
        }
        String oldName = suite.getName();
        // List.copyOf: apply() listeyi değiştirmeden önce eski halinin kopyası.
        List<Long> oldIds = List.copyOf(suite.getTestCaseIds());
        Map<String, String> oldDefaults = Map.copyOf(suite.getDefaultVariables());
        Map<Long, TestCaseResponse> testCases = apply(suite, name, request);
        String changes = new Changes()
                .add("Ad", oldName, name)
                .add("Test sırası", oldIds, suite.getTestCaseIds())
                // Denetim kaydına yalnızca adlar yazılır (bkz. ScenarioService.update).
                .add("Varsayılan değişkenler", new TreeSet<>(oldDefaults.keySet()),
                        new TreeSet<>(suite.getDefaultVariables().keySet()))
                .summary();
        auditService.record(null, AuditAction.UPDATE, AuditTargetType.TEST_SUITE, id, name, changes);
        return toResponse(testSuiteRepository.saveAndFlush(suite), testCases, namesOf(testCases));
    }

    public void delete(Long id) {
        TestSuite suite = getSuite(id);
        // Zamanlamanın takımı sessizce kaybolmasın: kullanıcı önce zamanlamayı silmeli (bkz. V13__run_schedule.sql).
        if (testSuiteRepository.isUsedInSchedule(id)) {
            throw new ConflictException("Bu test seti bir zamanlamada kullanılıyor. Önce zamanlamayı silin.");
        }
        testSuiteRepository.delete(suite);
        auditService.record(null, AuditAction.DELETE, AuditTargetType.TEST_SUITE, id, suite.getName(), null);
    }

    /** İsteği doğrulayıp entity'ye yazar; testleri de döner (yanıtı kurmak için). */
    private Map<Long, TestCaseResponse> apply(TestSuite suite, String name, TestSuiteRequest request) {
        // Set.add, eleman zaten varsa false döner: tekrar eden testi böyle yakalıyoruz.
        Set<Long> seen = new HashSet<>();
        for (Long testCaseId : request.testCaseIds()) {
            if (!seen.add(testCaseId)) {
                throw new BadRequestException("Bir test, test setinde yalnızca bir kez yer alabilir: " + testCaseId);
            }
        }
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(request.testCaseIds());
        for (Long testCaseId : request.testCaseIds()) {
            if (!testCases.containsKey(testCaseId)) {
                throw new NotFoundException("Test bulunamadı: " + testCaseId);
            }
        }
        // Eklenen testlerin API'lerinde de yetki gerekir (bkz. ScenarioService.apply).
        accessService.require(testCases.values().stream().map(TestCaseResponse::projectId).distinct().toList(),
                Permission.EDIT);
        // Veri seti (V18) yalnızca senaryolara bağlanır; takımda {{data.x}}'in değeri hiç gelmez ve test
        // "Tanımsız değişken" ile kalırdı. Bunu kaydederken söylüyoruz.
        List<String> dataColumns = InputVariables.dataColumns(request.testCaseIds().stream().map(testCases::get).toList());
        if (!dataColumns.isEmpty()) {
            throw new BadRequestException("Test setlerine veri seti bağlanamaz; şu testler veri seti değişkeni kullanıyor: "
                    + dataColumns.stream().map(c -> "{{" + Variables.DATA_PREFIX + c + "}}").toList()
                    + ". Bu testleri bir senaryoya ekleyin.");
        }
        // Adım çıktısı ({{steps.login.accessToken}}, Faz 2) de yalnızca senaryoda var: takımda testler bağımsız,
        // "önceki adım" yok.
        List<String> stepRefs = InputVariables.stepRefs(request.testCaseIds().stream().map(testCases::get).toList());
        if (!stepRefs.isEmpty()) {
            throw new BadRequestException("Test setlerinde adım çıktısı kullanılamaz; testler bağımsız çalışır. "
                    + "Şu başvurular yalnızca bir senaryoda anlamlı: "
                    + stepRefs.stream().map(r -> "{{" + r + "}}").toList() + ". Bu testleri bir senaryoya ekleyin.");
        }
        suite.setName(name);
        suite.setDescription(blankToNull(request.description()));
        suite.setTestCaseIds(request.testCaseIds());
        suite.setDefaultVariables(Variables.checkDefaults(request.defaultVariables()));
        InputVariables.requireDefaults(InputVariables.ofSuite(request.testCaseIds().stream().map(testCases::get).toList()),
                suite.getDefaultVariables(), "Test setinin");
        return testCases;
    }

    private Map<Long, String> namesOf(Map<Long, TestCaseResponse> testCases) {
        return projectNames.of(testCases.values().stream().map(TestCaseResponse::projectId).toList());
    }

    private static TestSuiteResponse toResponse(TestSuite suite, Map<Long, TestCaseResponse> testCases,
                                                Map<Long, String> projectNames) {
        List<TestSuiteResponse.Item> items = new ArrayList<>();
        var projectIds = new LinkedHashSet<Long>();
        List<Long> ids = suite.getTestCaseIds();
        for (int i = 0; i < ids.size(); i++) {
            TestCaseResponse testCase = testCases.get(ids.get(i));
            projectIds.add(testCase.projectId());
            items.add(new TestSuiteResponse.Item(i + 1, testCase.id(), testCase.name(), testCase.method(),
                    testCase.path(), testCase.projectId(), projectNames.get(testCase.projectId())));
        }
        List<ProjectRef> projects = projectIds.stream()
                .map(pid -> new ProjectRef(pid, projectNames.get(pid)))
                .toList();
        List<String> inputs = InputVariables.ofSuite(ids.stream().map(testCases::get).toList());
        return new TestSuiteResponse(suite.getId(), suite.getName(), suite.getDescription(), projects, items,
                // TreeMap: JSONB anahtar sırasını korumaz; ekrana hep ada göre sıralı gitsin.
                new TreeMap<>(suite.getDefaultVariables()), inputs, suite.getCreatedAt(), suite.getUpdatedAt());
    }

    private TestSuite getSuite(Long id) {
        return testSuiteRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Test seti bulunamadı: " + id));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
