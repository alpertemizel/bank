package com.demir.testhub.scenario;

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
import com.demir.testhub.dataset.DatasetRef;
import com.demir.testhub.dataset.DatasetRows;
import com.demir.testhub.dataset.DatasetService;
import com.demir.testhub.project.ProjectNames;
import com.demir.testhub.project.ProjectRef;
import com.demir.testhub.testcase.InputVariables;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testcase.TestCaseService;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.variable.Placeholders;
import com.demir.testhub.variable.VariableRef;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
 * - Temizlik adımları (V23) en sonda durur; ana adımlar nasıl biterse bitsin çalışır (bkz. ScenarioRunService).
 * - Girdi eşlemesi (V26, bkz. StepInput): eşlenen ad adımın testinde kullanılıyor olmalı; değerindeki başvurular
 *   da diğer başvurular gibi denetlenir (önceki adım, veri seti sütunu, varsayılan değişken).
 * - Adım anahtarı (V19): her adımın senaryoda tekil bir anahtarı var. Bir adım {{steps.login.accessToken}}
 *   kullanıyorsa "login" anahtarlı adım ONDAN ÖNCE gelmeli ve testi accessToken'ı yanıttan çekmeli.
 *
 * Veri seti ve adım başvuruları kaydederken de çalıştırırken de denetlenir: arada test ya da veri seti
 * değişmiş olabilir (ör. login testinden accessToken çekimi kaldırılmış).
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
    private final AccessService accessService;

    public ScenarioService(ScenarioRepository scenarioRepository, TestCaseService testCaseService,
                           DatasetService datasetService, ProjectNames projectNames, AuditService auditService,
                           AccessService accessService) {
        this.scenarioRepository = scenarioRepository;
        this.testCaseService = testCaseService;
        this.datasetService = datasetService;
        this.projectNames = projectNames;
        this.auditService = auditService;
        this.accessService = accessService;
    }

    /**
     * Çalıştırılacak bir adım: kayıtlı hali ve (test adımıysa) testinin tam hali.
     *
     * @param testCase yalnızca test çalıştıran adımda (REQUEST, POLL) dolu; bekleme ve atama adımlarında null
     */
    public record RunStep(ScenarioStep step, TestCaseResponse testCase) {

        public String key() {
            return step.stepKey();
        }

        public StepType type() {
            return step.type();
        }

        public StepPhase phase() {
            return step.phase();
        }

        /** Ekranda görünen ad: verilen ad; yoksa testin adı ya da türün adı ("Bekle"). */
        public String displayName() {
            if (step.name() != null) {
                return step.name();
            }
            return testCase != null ? testCase.name() : StepRules.typeLabel(step.type());
        }

        /**
         * Sonraki adımlara verdiği değerlerin adları ({{steps.anahtar.ad}} içindeki "ad"):
         * test ve sorgula adımında httpStatus + yanıttan çektikleri (sorgulamada son yanıttan), atama adımında
         * atadıkları, beklemede hiçbiri.
         */
        public List<String> outputs() {
            return switch (step.type()) {
                case REQUEST, POLL -> {
                    // LinkedHashSet: testin kendisi "httpStatus" adında bir değişken çekiyorsa iki kez yazılmasın.
                    Set<String> names = new LinkedHashSet<>();
                    names.add(StepRules.HTTP_STATUS);
                    testCase.extractions().forEach(e -> names.add(e.variable()));
                    yield List.copyOf(names);
                }
                case SET_VARIABLE -> step.assignments().stream().map(Assignment::name).toList();
                case DELAY -> List.of();
            };
        }

        /** Değişken toplama için sırayla kullanılan başvurular ve üretilen adlar (bkz. InputVariables.Segment). */
        List<InputVariables.Segment> segments() {
            List<InputVariables.Segment> segments = new ArrayList<>();
            segments.add(new InputVariables.Segment(StepRules.conditionRefs(step), List.of()));
            switch (step.type()) {
                case REQUEST -> segments.addAll(testSegments());
                case POLL -> {
                    segments.addAll(testSegments());
                    // Bitme koşulu yanıttan sonra hesaplanır: testin çektiği değişkenleri kullanabilir.
                    segments.add(new InputVariables.Segment(StepRules.untilRefs(step), List.of()));
                }
                case SET_VARIABLE -> step.assignments().forEach(a -> segments.add(
                        new InputVariables.Segment(Placeholders.refsIn(a.formula()), List.of(a.name()))));
                case DELAY -> {
                }
            }
            return segments;
        }

        /**
         * Test adımının parçaları. Girdi eşlemesi varsa (Faz 7): önce eşleme değerlerinin başvuruları kullanılır;
         * testin eşlenen düz değişkenleri ({{hesapNo}}) ise dışarıdan istenmez, değerleri eşlemeden gelir.
         */
        private List<InputVariables.Segment> testSegments() {
            Set<String> mapped = new HashSet<>(step.inputList().stream().map(StepInput::name).toList());
            List<InputVariables.Segment> segments = new ArrayList<>();
            segments.add(new InputVariables.Segment(StepRules.inputRefs(step), List.of()));
            for (InputVariables.Segment segment : InputVariables.segmentsOf(testCase)) {
                List<VariableRef> refs = segment.refs().stream()
                        .filter(ref -> !(ref.kind() == VariableRef.Kind.PLAIN && mapped.contains(ref.name())))
                        .toList();
                segments.add(new InputVariables.Segment(refs, segment.produces()));
            }
            return segments;
        }

        /** Adımın tüm başvuruları: koşul, istek, doğrulamalar, atama formülleri. */
        List<VariableRef> allRefs() {
            return segments().stream().flatMap(s -> s.refs().stream()).toList();
        }
    }

    /**
     * Senaryo ve adımlarındaki testlerin tam hali (çalıştırma motoru için).
     *
     * @param dataset bağlı veri setinin satırları; bağlı değilse null
     */
    public record Loaded(ScenarioResponse scenario, List<RunStep> steps, DatasetRows dataset) {

        /** Test adımlarının testleri, sırasıyla (bekleme ve atama adımlarının testi yok). */
        public List<TestCaseResponse> testCases() {
            return steps.stream().map(RunStep::testCase).filter(Objects::nonNull).toList();
        }

        /** Adımlardaki projeler, ilk geçtikleri sırayla (her biri için bir ortam seçilecek). */
        public List<Long> projectIds() {
            return List.copyOf(new LinkedHashSet<>(testCases().stream().map(TestCaseResponse::projectId).toList()));
        }

        /**
         * Başlangıç değişkenleri: önce senaryonun varsayılanları, üstüne verilenler (verilen kazanır).
         * Senaryonun dışarıdan istediği bir değişken yine de yoksa 400: yarıda "Tanımsız değişken" ile kalıp
         * geçmişe başarısız bir kayıt düşmesindense eksik baştan söylenir. Zamanlama kaydederken de kullanılır.
         *
         * Veri setinin çalışmaya hazır olduğu (checkDataset) ve adım başvurularının hâlâ geçerli olduğu
         * (checkStepRefs) da burada denetlenir.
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
            checkStepRefs(steps);
            StepRules.checkPollTests(steps);
            return variables;
        }
    }

    /** Yalnızca kullanıcının, dokunduğu TÜM API'leri görebildiği senaryolar. */
    @Transactional(readOnly = true)
    public List<ScenarioResponse> findAll() {
        ProjectScope visible = accessService.visibleProjects();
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
                .filter(s -> visible.covers(s.projects().stream().map(ProjectRef::id).toList()))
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
                runSteps(scenario.getSteps(), testCases), dataset);
    }

    public ScenarioResponse create(ScenarioRequest request) {
        String name = request.name().trim();
        if (scenarioRepository.existsByName(name)) {
            throw new ConflictException("Bu isimde bir senaryo zaten var: " + name);
        }
        Scenario scenario = new Scenario();
        Applied applied = apply(scenario, name, request);
        Scenario saved = scenarioRepository.save(scenario);
        String details = saved.getSteps().size() + " adım"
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
        // apply() adımları değiştirmeden önce eski hallerinin özeti (denetim kaydı için).
        List<String> oldSteps = stepLabels(scenario.getSteps());
        Map<String, String> oldDefaults = Map.copyOf(scenario.getDefaultVariables());
        Long oldDatasetId = scenario.getDatasetId();
        Applied applied = apply(scenario, name, request);
        String changes = new Changes()
                .add("Ad", oldName, name)
                .add("Adımlar", oldSteps, stepLabels(scenario.getSteps()))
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
        List<ScenarioRequest.StepRequest> requested = request.steps();
        if (requested.isEmpty()) {
            throw new BadRequestException("Senaryoda en az bir adım olmalı");
        }
        if (requested.size() > ScenarioRequest.MAX_STEPS) {
            throw new BadRequestException("Bir senaryoda en fazla " + ScenarioRequest.MAX_STEPS + " adım olabilir");
        }
        // Önce ana adımlar, sonra temizlik; en az bir ana test adımı (ortam seçimi de test adımlarının projesinden).
        StepRules.checkPhases(requested);
        List<Long> ids = requested.stream()
                .filter(s -> s.type().runsTest() && s.testCaseId() != null)
                .map(ScenarioRequest.StepRequest::testCaseId)
                .toList();
        Map<Long, TestCaseResponse> testCases = testCaseService.findAllByIds(ids);
        for (Long testCaseId : ids) {
            if (!testCases.containsKey(testCaseId)) {
                throw new NotFoundException("Test bulunamadı: " + testCaseId);
            }
        }
        // Adresteki senaryonun yetkisini AccessInterceptor denetledi; burada YENİ adımların API'leri. Yoksa biri,
        // yetkisi olmayan bir API'nin testini kendi senaryosuna ekleyip çalıştırabilirdi.
        accessService.require(testCases.values().stream().map(TestCaseResponse::projectId).distinct().toList(),
                Permission.EDIT);
        List<ScenarioStep> steps = withKeys(requested, testCases);
        List<RunStep> runSteps = runSteps(steps, testCases);
        checkInputs(runSteps);
        checkStepRefs(runSteps);
        StepRules.checkPollTests(runSteps);

        DatasetRef dataset = null;
        if (request.datasetId() != null) {
            dataset = datasetService.refsByIds(List.of(request.datasetId())).get(request.datasetId());
            if (dataset == null) {
                throw new NotFoundException("Veri seti bulunamadı: " + request.datasetId());
            }
        }
        // Kaydederken boş veri seti kabul (satırlar sonra eklenebilir); çalıştırırken değil.
        checkDataset(dataColumns(runSteps), dataset, false);

        scenario.setName(name);
        scenario.setDescription(blankToNull(request.description()));
        scenario.setSteps(steps);
        scenario.setDefaultVariables(Variables.checkDefaults(request.defaultVariables()));
        scenario.setDatasetId(request.datasetId());
        InputVariables.requireDefaults(inputVariables(runSteps), scenario.getDefaultVariables(), "Senaryonun");
        return new Applied(testCases, dataset);
    }

    /**
     * Senaryonun dışarıdan istediği düz değişkenler: adımlarda (koşul, istek, doğrulama, atama formülü) kullanılıp
     * önceki bir adımca çekilmeyen ya da atanmayanlar.
     */
    private static List<String> inputVariables(List<RunStep> steps) {
        return InputVariables.ofSegments(steps.stream().flatMap(s -> s.segments().stream()).toList());
    }

    /** Adımların {{data.x}} ile kullandığı veri seti sütunları, ilk geçtikleri sırayla. */
    private static List<String> dataColumns(List<RunStep> steps) {
        Set<String> columns = new LinkedHashSet<>();
        steps.forEach(s -> s.allRefs().stream()
                .filter(ref -> ref.kind() == VariableRef.Kind.DATA)
                .forEach(ref -> columns.add(ref.name())));
        return List.copyOf(columns);
    }

    /**
     * İstenen adımlara anahtarlarını verir ve türlerine göre denetler (StepRules). Yazılan anahtar denetlenir
     * (biçim, tekillik); boş bırakılanlar testin adından ya da adımın adından üretilir ("Token al" → "tokenAl",
     * adsız bekleme → "bekle"), yazılanlarla çakışmayacak şekilde.
     */
    private static List<ScenarioStep> withKeys(List<ScenarioRequest.StepRequest> requested,
                                               Map<Long, TestCaseResponse> testCases) {
        // Önce yazılan anahtarlar: üretilen bir anahtar, sonradan gelen yazılı bir anahtarı "kapmasın".
        Set<String> taken = new HashSet<>();
        for (int i = 0; i < requested.size(); i++) {
            String key = blankToNull(requested.get(i).key());
            if (key != null) {
                StepKeys.check(key, i + 1);
                // Locale.ROOT: büyük/küçük harf çevirisi dilden bağımsız olsun (Türkçede "I" → "ı" olur).
                if (!taken.add(key.toLowerCase(Locale.ROOT))) {
                    throw new BadRequestException("Aynı adım anahtarı iki kez kullanılmış: " + key
                            + ". Her adımın anahtarı senaryoda tekil olmalı.");
                }
            }
        }
        List<ScenarioStep> steps = new ArrayList<>();
        for (int i = 0; i < requested.size(); i++) {
            ScenarioRequest.StepRequest step = requested.get(i);
            String key = blankToNull(step.key());
            if (key == null) {
                TestCaseResponse testCase = step.testCaseId() == null ? null : testCases.get(step.testCaseId());
                key = StepKeys.suggest(StepRules.keySource(step, testCase == null ? null : testCase.name()), taken);
                taken.add(key.toLowerCase(Locale.ROOT));
            }
            steps.add(StepRules.normalize(step, key, i + 1));
        }
        return steps;
    }

    /**
     * Adımların {{steps.anahtar.degisken}} başvuruları geçerli mi? Koşullar, istekler, doğrulamalar ve atama
     * formülleri denetlenir.
     * - "anahtar" senaryoda bir adım olmalı ve BU adımdan ÖNCE çalışmalı. (Doğrulamaların beklenen değerinde adımın
     *   kendi anahtarı da olur: yanıt geldikten sonra kendi çektiğini karşılaştırabilir. Sorgula adımının bitme
     *   koşulu da öyle: her yanıttan sonra hesaplanır. Adımın koşulu ise adımdan önce hesaplanır, kendi çıktısını
     *   göremez.)
     * - O adımın "degisken" diye bir çıktısı olmalı (bkz. RunStep.outputs: test adımında httpStatus ve yanıttan
     *   çektikleri, atama adımında atadıkları).
     * Sorunların hepsi tek mesajda: kullanıcı tek tek kaydedip tek tek öğrenmesin.
     */
    static void checkStepRefs(List<RunStep> steps) {
        Map<String, Integer> indexByKey = new HashMap<>();
        for (int i = 0; i < steps.size(); i++) {
            indexByKey.put(steps.get(i).key(), i);
        }
        List<String> problems = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            RunStep step = steps.get(i);
            // Lambda'lar yalnızca değişmeyen ("effectively final") yerel değişkenleri kullanabilir; döngü sayacı i
            // her turda değiştiği için sabit bir kopyası alınıyor.
            int index = i;
            Set<String> seen = new LinkedHashSet<>();
            for (VariableRef ref : StepRules.conditionRefs(step.step())) {
                checkStepRef(ref, index, false, steps, indexByKey, seen, problems);
            }
            switch (step.type()) {
                case REQUEST, POLL -> {
                    // Girdi değerleri istekten önce hesaplanır: adımın kendi çıktısını göremez.
                    StepRules.inputRefs(step.step())
                            .forEach(ref -> checkStepRef(ref, index, false, steps, indexByKey, seen, problems));
                    InputVariables.TestRefs refs = InputVariables.refsOf(step.testCase());
                    refs.request().forEach(ref -> checkStepRef(ref, index, false, steps, indexByKey, seen, problems));
                    refs.assertions().forEach(ref -> checkStepRef(ref, index, true, steps, indexByKey, seen, problems));
                    StepRules.untilRefs(step.step())
                            .forEach(ref -> checkStepRef(ref, index, true, steps, indexByKey, seen, problems));
                }
                case SET_VARIABLE -> step.step().assignments().forEach(a -> Placeholders.refsIn(a.formula())
                        .forEach(ref -> checkStepRef(ref, index, false, steps, indexByKey, seen, problems)));
                case DELAY -> {
                }
            }
        }
        if (!problems.isEmpty()) {
            throw new BadRequestException("Adım çıktısı başvurusu geçersiz. " + String.join(" ", problems));
        }
    }

    /**
     * Girdi eşlemesindeki adlar adımın testinde kullanılıyor mu? Kullanılmayan bir ad büyük olasılıkla yazım hatası
     * ya da sonradan değişmiş bir testtir; eşleme sessizce boşa gitmesin. Yalnızca kaydederken denetlenir: test
     * sonradan değişirse kullanılmayan eşleme çalıştırmayı bozmaz, yalnızca etkisiz kalır.
     */
    static void checkInputs(List<RunStep> steps) {
        List<String> problems = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            RunStep step = steps.get(i);
            if (!step.type().runsTest() || step.step().inputList().isEmpty()) {
                continue;
            }
            Set<String> used = new LinkedHashSet<>();
            InputVariables.refsOf(step.testCase()).all().stream()
                    .filter(ref -> ref.kind() == VariableRef.Kind.PLAIN)
                    .forEach(ref -> used.add(ref.name()));
            for (StepInput input : step.step().inputList()) {
                if (!used.contains(input.name())) {
                    problems.add((i + 1) + ". adım ('" + step.displayName() + "'): testi {{" + input.name()
                            + "}} değişkenini kullanmıyor"
                            + (used.isEmpty() ? "; testin girdisi yok." : ". Testin girdileri: " + String.join(", ", used) + "."));
                }
            }
        }
        if (!problems.isEmpty()) {
            throw new BadRequestException("Girdi eşlemesi geçersiz. " + String.join(" ", problems));
        }
    }

    private static void checkStepRef(VariableRef ref, int index, boolean inAssertion, List<RunStep> steps,
                                     Map<String, Integer> indexByKey, Set<String> seen, List<String> problems) {
        if (ref.kind() != VariableRef.Kind.STEP || !seen.add(ref.raw())) {
            return;
        }
        String where = (index + 1) + ". adım ('" + steps.get(index).displayName() + "'): {{" + ref.raw() + "}} ";
        Integer source = indexByKey.get(ref.stepKey());
        if (source == null) {
            problems.add(where + "— senaryoda '" + ref.stepKey() + "' anahtarlı adım yok. Adım anahtarları: "
                    + String.join(", ", indexByKey.keySet().stream().sorted().toList()) + ".");
            return;
        }
        if (source > index || (source == index && !inAssertion)) {
            problems.add(where + "— '" + ref.stepKey() + "' adımı " + (source == index ? "bu adımın kendisi" : "bu adımdan sonra")
                    + " çalışıyor; yalnızca önceki adımların çıktısı kullanılabilir.");
            return;
        }
        RunStep sourceStep = steps.get(source);
        List<String> outputs = sourceStep.outputs();
        if (!outputs.contains(ref.name())) {
            String what = switch (sourceStep.type()) {
                case REQUEST, POLL -> "adımının testi ('" + sourceStep.testCase().name() + "') '" + ref.name()
                        + "' değişkenini yanıttan çekmiyor";
                case SET_VARIABLE -> "adımı '" + ref.name() + "' değişkenini atamıyor";
                case DELAY -> "adımı bir bekleme adımı, çıktısı yok";
            };
            problems.add(where + "— '" + ref.stepKey() + "' " + what
                    + (outputs.isEmpty() ? "." : ". Çıktıları: " + String.join(", ", outputs) + "."));
        }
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

    private static List<RunStep> runSteps(List<ScenarioStep> steps, Map<Long, TestCaseResponse> testCases) {
        return steps.stream()
                .map(s -> new RunStep(s, s.type().runsTest() ? testCases.get(s.testCaseId()) : null))
                .toList();
    }

    // Denetim kaydı için: "login (#4)", "bekle (2000 ms)", "hesapla (beklenen, fark)",
    // "durum (#9, {{steps.durum.status}} == 'DONE' olana kadar her 2000 ms, en fazla 60000 ms)"; koşulluysa koşulu da.
    // Test id'si de yazılır; aynı anahtar başka teste verilmiş olabilir.
    private static List<String> stepLabels(List<ScenarioStep> steps) {
        return steps.stream().map(s -> s.stepKey() + switch (s.type()) {
            case REQUEST -> " (#" + s.testCaseId() + ")";
            case DELAY -> " (" + s.delayMs() + " ms)";
            case SET_VARIABLE -> " (" + String.join(", ", s.assignments().stream().map(Assignment::name).toList()) + ")";
            case POLL -> " (#" + s.testCaseId() + ", " + s.untilCondition() + " olana kadar her " + s.pollIntervalMs()
                    + " ms, en fazla " + s.pollTimeoutMs() + " ms)";
        } + (s.condition() == null ? "" : " koşul: " + s.condition())
                + (s.inputList().isEmpty() ? "" : " girdiler: " + String.join(", ",
                s.inputList().stream().map(i -> i.name() + "=" + i.value()).toList()))
                + (s.phase() == StepPhase.CLEANUP ? " [temizlik]" : "")).toList();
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
        List<RunStep> runSteps = runSteps(scenario.getSteps(), testCases);
        for (int i = 0; i < runSteps.size(); i++) {
            RunStep run = runSteps.get(i);
            ScenarioStep step = run.step();
            TestCaseResponse testCase = run.testCase();
            if (testCase != null) {
                projectIds.add(testCase.projectId());
            }
            steps.add(new ScenarioResponse.Step(i + 1, step.stepKey(), step.type(), step.phase(), step.name(),
                    run.displayName(),
                    step.condition(),
                    testCase == null ? null : testCase.id(),
                    testCase == null ? null : testCase.name(),
                    testCase == null ? null : testCase.method(),
                    testCase == null ? null : testCase.path(),
                    testCase == null ? null : testCase.projectId(),
                    testCase == null ? null : projectNames.get(testCase.projectId()),
                    step.delayMs(), step.assignments(), step.untilCondition(), step.pollIntervalMs(),
                    step.pollTimeoutMs(), run.outputs(), step.inputList()));
        }
        List<ProjectRef> projects = projectIds.stream()
                .map(pid -> new ProjectRef(pid, projectNames.get(pid)))
                .toList();
        return new ScenarioResponse(scenario.getId(), scenario.getName(), scenario.getDescription(), projects, steps,
                // TreeMap: JSONB anahtar sırasını korumaz; ekrana hep ada göre sıralı gitsin.
                new TreeMap<>(scenario.getDefaultVariables()), inputVariables(runSteps), dataset,
                dataColumns(runSteps), scenario.getCreatedAt(), scenario.getUpdatedAt());
    }

    private Scenario getScenario(Long id) {
        return scenarioRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Senaryo bulunamadı: " + id));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
