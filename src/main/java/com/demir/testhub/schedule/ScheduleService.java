package com.demir.testhub.schedule;

import com.demir.testhub.access.AccessService;
import com.demir.testhub.access.AccessTarget;
import com.demir.testhub.access.Permission;
import com.demir.testhub.access.ProjectScope;
import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.Changes;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.environment.ProjectEnvironment;
import com.demir.testhub.scenario.Scenario;
import com.demir.testhub.scenario.ScenarioRepository;
import com.demir.testhub.scenario.ScenarioService;
import com.demir.testhub.suite.TestSuite;
import com.demir.testhub.suite.TestSuiteRepository;
import com.demir.testhub.suite.TestSuiteService;
import com.demir.testhub.testcase.Variables;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Zamanlama iş kuralları:
 * - Zamanlama bir takımı YA DA bir senaryoyu çalıştırır (V17); tam olarak biri seçilmeli (değilse 400).
 * - Zamanlama bir projeye ait değildir (V14). Takımdaki/senaryodaki her proje için bir ortam seçilmeli (değilse 400);
 *   seçilen ortam o projenin olmalı (değilse 404). Takımda olmayan projelerin seçimi saklanmaz.
 * - Aynı isimde iki zamanlama olamaz (409).
 * - Cron ifadesi ve saat dilimi geçerli olmalı, en az bir kez çalışmalı ve min-interval'dan sık olmamalı (400).
 * - Zamanlamada kullanılan takım, senaryo ve ortam silinemez (TestSuiteService / ScenarioService / EnvironmentService → 409).
 *
 * Zamanlayıcı için iki metot da burada (claimNextDue, recordOutcome): tabloya yazan her şey tek yerde dursun.
 */
@Service
@Transactional
public class ScheduleService {

    private static final int PREVIEW_COUNT = 5;
    private static final int MAX_MESSAGE_LENGTH = 500;

    private final RunScheduleRepository scheduleRepository;
    private final TestSuiteRepository testSuiteRepository;
    private final TestSuiteService testSuiteService;
    private final ScenarioRepository scenarioRepository;
    private final ScenarioService scenarioService;
    private final EnvironmentService environmentService;
    private final AuditService auditService;
    private final ScheduleProperties properties;
    private final AccessService accessService;

    public ScheduleService(RunScheduleRepository scheduleRepository, TestSuiteRepository testSuiteRepository,
                           TestSuiteService testSuiteService, ScenarioRepository scenarioRepository,
                           ScenarioService scenarioService, EnvironmentService environmentService,
                           AuditService auditService, ScheduleProperties properties,
                           AccessService accessService) {
        this.scheduleRepository = scheduleRepository;
        this.testSuiteRepository = testSuiteRepository;
        this.testSuiteService = testSuiteService;
        this.scenarioRepository = scenarioRepository;
        this.scenarioService = scenarioService;
        this.environmentService = environmentService;
        this.auditService = auditService;
        this.properties = properties;
        this.accessService = accessService;
    }

    /** Zamanlayıcının çalıştıracağı iş: transaction bittikten sonra da kullanılabilen düz bir kopya. */
    /** suiteId ile scenarioId'den yalnızca biri dolu. */
    public record Claim(Long scheduleId, String name, Long suiteId, Long scenarioId, Map<Long, Long> environments,
                        Map<String, String> variables) {

        // Değişken değerleri loglara düşmesin.
        @Override
        public String toString() {
            return "Claim[scheduleId=" + scheduleId + ", name=" + name + "]";
        }
    }

    /** Yalnızca kullanıcının, dokunduğu TÜM API'leri görebildiği zamanlamalar. */
    @Transactional(readOnly = true)
    public List<ScheduleResponse> findAll() {
        ProjectScope visible = accessService.visibleProjects();
        return scheduleRepository.findAllByOrderByName().stream()
                .filter(s -> visible.covers(s.getEnvironments().keySet()))
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public ScheduleResponse findById(Long id) {
        return toResponse(getSchedule(id));
    }

    // Veritabanına hiç dokunmuyor; NOT_SUPPORTED ile boşuna bağlantı/transaction açılmaz.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public CronPreviewResponse preview(String cron, String timeZone) {
        String normalized = CronRules.normalize(cron);
        String zoneName = zoneOrDefault(timeZone);
        CronExpression expression = CronRules.parse(normalized);
        ZoneId zone = CronRules.zone(zoneName);
        Instant now = Instant.now();
        CronRules.check(expression, zone, now, properties.minInterval());
        return new CronPreviewResponse(normalized, zone.getId(), CronRules.upcoming(expression, zone, now, PREVIEW_COUNT));
    }

    public ScheduleResponse create(ScheduleRequest request) {
        String name = request.name().trim();
        if (scheduleRepository.existsByName(name)) {
            throw new ConflictException("Bu isimde bir zamanlama zaten var: " + name);
        }
        RunSchedule schedule = new RunSchedule();
        String environments = apply(schedule, name, request);
        RunSchedule saved = scheduleRepository.save(schedule);
        auditService.record(null, AuditAction.CREATE, AuditTargetType.SCHEDULE, saved.getId(), name,
                describe(saved, environments));
        return toResponse(saved);
    }

    public ScheduleResponse update(Long id, ScheduleRequest request) {
        RunSchedule schedule = getSchedule(id);
        String name = request.name().trim();
        if (scheduleRepository.existsByNameAndIdNot(name, id)) {
            throw new ConflictException("Bu isimde bir zamanlama zaten var: " + name);
        }
        String oldName = schedule.getName();
        String oldTarget = schedule.targetLabel();
        String oldEnvironment = summary(schedule.getEnvironments());
        String oldCron = schedule.getCron();
        String oldZone = schedule.getTimeZone();
        boolean oldEnabled = schedule.isEnabled();
        String newEnvironment = apply(schedule, name, request);
        String changes = new Changes()
                .add("Ad", oldName, name)
                .add("Çalıştırılan", oldTarget, schedule.targetLabel())
                .add("Ortam", oldEnvironment, newEnvironment)
                .add("Cron", oldCron, schedule.getCron())
                .add("Saat dilimi", oldZone, schedule.getTimeZone())
                .add("Durum", onOff(oldEnabled), onOff(schedule.isEnabled()))
                .summary();
        auditService.record(null, AuditAction.UPDATE, AuditTargetType.SCHEDULE, id, name, changes);
        return toResponse(scheduleRepository.saveAndFlush(schedule));
    }

    public void delete(Long id) {
        RunSchedule schedule = getSchedule(id);
        scheduleRepository.delete(schedule);
        auditService.record(null, AuditAction.DELETE, AuditTargetType.SCHEDULE, id, schedule.getName(), null);
    }

    /**
     * Zamanı gelmiş bir zamanlamayı "üstüne alır": bir sonraki çalışma anını hemen ilerletir ve çalıştırılacak
     * işi döner. Takım bu transaction'ın DIŞINDA çalışır (dakikalar sürebilir; kilit ve bağlantı tutulmasın).
     *
     * Sonraki an, eski nextRunAt'ten değil "now"dan hesaplanır: uygulama 3 gün kapalı kaldıysa kaçırılan
     * gece çalışmaları art arda 3 kez değil, açılışta bir kez yapılır.
     *
     * @return zamanı gelmiş zamanlama yoksa boş
     */
    public Optional<Claim> claimNextDue(Instant now) {
        return scheduleRepository.lockNextDue(now).map(schedule -> {
            Instant next = CronRules.next(CronRules.parse(schedule.getCron()), CronRules.zone(schedule.getTimeZone()), now);
            schedule.setNextRunAt(next);
            if (next == null) {
                // İfade bir daha çalışmayacak (kayıtta denetlendi ama takvim ilerledi): kendiliğinden kapanır.
                schedule.setEnabled(false);
            }
            return new Claim(schedule.getId(), schedule.getName(),
                    schedule.getSuite() == null ? null : schedule.getSuite().getId(),
                    schedule.getScenario() == null ? null : schedule.getScenario().getId(),
                    Map.copyOf(schedule.getEnvironments()), Map.copyOf(schedule.getVariables()));
        });
    }

    /** Çalışmanın sonucunu yazar. Zamanlama bu arada silindiyse sessizce geçer. */
    public void recordOutcome(Long scheduleId, Instant runAt, Long runId, ScheduleStatus status, String message) {
        scheduleRepository.findById(scheduleId).ifPresent(schedule ->
                schedule.recordOutcome(runAt, runId, status, truncate(message)));
    }

    /**
     * İsteği doğrulayıp entity'ye yazar; sonraki çalışma anını da hesaplar.
     *
     * @return seçilen ortamların özeti (denetim kaydı için), ör. "Auth: DEV, PayHub: TEST"
     */
    private String apply(RunSchedule schedule, String name, ScheduleRequest request) {
        // Takım ya da senaryo: tam olarak biri seçilmeli (veritabanındaki CHECK'in aynısı, ama anlaşılır mesajla).
        if ((request.suiteId() == null) == (request.scenarioId() == null)) {
            throw new BadRequestException("Bir test seti ya da bir senaryo seçilmeli (ikisi birden değil)");
        }
        Variables.checkInput(request.variables());
        // Zamanlayıcı bu işi sonradan kullanıcısız çalıştırır; yetki bu yüzden ŞİMDİ denetlenir.
        if (request.suiteId() != null) {
            accessService.require(AccessTarget.SUITE, request.suiteId(), Permission.EDIT);
        } else {
            accessService.require(AccessTarget.SCENARIO, request.scenarioId(), Permission.EDIT);
        }
        TestSuite suite = null;
        Scenario scenario = null;
        List<Long> projectIds;
        // Eksik değişkeni kaydederken yakala: gece 02:00'de ERROR almaktansa kullanıcı şimdi görsün.
        // Varsayılanlar sonradan silinirse çalışma anındaki kontrol (SuiteRunService/ScenarioRunService) yine yakalar.
        if (request.suiteId() != null) {
            suite = testSuiteRepository.findById(request.suiteId())
                    .orElseThrow(() -> new NotFoundException("Test seti bulunamadı: " + request.suiteId()));
            TestSuiteService.Loaded loaded = testSuiteService.load(suite.getId());
            loaded.startingVariables(request.variables(), "Zamanlamada eksik değişken");
            projectIds = loaded.projectIds();
        } else {
            scenario = scenarioRepository.findById(request.scenarioId())
                    .orElseThrow(() -> new NotFoundException("Senaryo bulunamadı: " + request.scenarioId()));
            ScenarioService.Loaded loaded = scenarioService.load(scenario.getId());
            loaded.startingVariables(request.variables(), "Zamanlamada eksik değişken");
            projectIds = loaded.projectIds();
        }
        Map<Long, ProjectEnvironment> environments = environmentService.resolveSelection(
                projectIds, request.environments());
        // Yalnızca takımdaki/senaryodaki projelerin seçimi saklanır; istekteki fazlalıklar atılır.
        Map<Long, Long> selection = new LinkedHashMap<>();
        environments.forEach((projectId, e) -> selection.put(projectId, e.environmentId()));

        String cron = CronRules.normalize(request.cron());
        CronExpression expression = CronRules.parse(cron);
        ZoneId zone = CronRules.zone(zoneOrDefault(request.timeZone()));
        Instant now = Instant.now();
        CronRules.check(expression, zone, now, properties.minInterval());

        schedule.setName(name);
        schedule.setSuite(suite);
        schedule.setScenario(scenario);
        schedule.setEnvironments(selection);
        schedule.setCron(cron);
        schedule.setTimeZone(zone.getId());
        schedule.setVariables(Map.copyOf(request.variables()));
        schedule.setEnabled(request.enabled());
        // Her kayıtta yeniden hesaplanır: cron değiştiyse eski zaman geçersiz, kapalıysa zaman yok.
        schedule.setNextRunAt(request.enabled() ? CronRules.next(expression, zone, now) : null);
        return ProjectEnvironment.summary(environments.values());
    }

    private ScheduleResponse toResponse(RunSchedule schedule) {
        return ScheduleResponse.from(schedule, environmentService.describe(schedule.getEnvironments()));
    }

    private String summary(Map<Long, Long> selection) {
        return environmentService.describe(selection).stream()
                .map(e -> e.projectName() + ": " + e.environmentName())
                .reduce((a, b) -> a + ", " + b)
                .orElse("");
    }

    private String zoneOrDefault(String timeZone) {
        return timeZone == null || timeZone.isBlank() ? properties.defaultTimeZone() : timeZone;
    }

    private static String describe(RunSchedule s, String environments) {
        return s.targetLabel() + "; ortam: " + environments + "; cron: "
                + s.getCron() + " (" + s.getTimeZone() + "); " + onOff(s.isEnabled());
    }

    private static String onOff(boolean enabled) {
        return enabled ? "açık" : "kapalı";
    }

    private static String truncate(String value) {
        if (value == null || value.length() <= MAX_MESSAGE_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_MESSAGE_LENGTH - 1) + "…";
    }

    private RunSchedule getSchedule(Long id) {
        return scheduleRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Zamanlama bulunamadı: " + id));
    }
}
