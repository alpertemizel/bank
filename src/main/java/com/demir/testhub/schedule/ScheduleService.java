package com.demir.testhub.schedule;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.Changes;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.demir.testhub.suite.TestSuite;
import com.demir.testhub.suite.TestSuiteRepository;
import com.demir.testhub.testcase.Variables;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Zamanlama iş kuralları:
 * - Zamanlama var olan bir projeye bağlıdır; takım ve ortam da aynı projenin olmalı (değilse 404).
 * - Bir projede aynı isimde iki zamanlama olamaz (409).
 * - Cron ifadesi ve saat dilimi geçerli olmalı, en az bir kez çalışmalı ve min-interval'dan sık olmamalı (400).
 * - Zamanlamada kullanılan takım ve ortam silinemez (TestSuiteService / EnvironmentService → 409).
 *
 * Zamanlayıcı için iki metot da burada (claimNextDue, recordOutcome): tabloya yazan her şey tek yerde dursun.
 */
@Service
@Transactional
public class ScheduleService {

    private static final int PREVIEW_COUNT = 5;
    private static final int MAX_MESSAGE_LENGTH = 500;

    private final RunScheduleRepository scheduleRepository;
    private final ProjectRepository projectRepository;
    private final TestSuiteRepository testSuiteRepository;
    private final EnvironmentService environmentService;
    private final AuditService auditService;
    private final ScheduleProperties properties;

    public ScheduleService(RunScheduleRepository scheduleRepository, ProjectRepository projectRepository,
                           TestSuiteRepository testSuiteRepository, EnvironmentService environmentService,
                           AuditService auditService, ScheduleProperties properties) {
        this.scheduleRepository = scheduleRepository;
        this.projectRepository = projectRepository;
        this.testSuiteRepository = testSuiteRepository;
        this.environmentService = environmentService;
        this.auditService = auditService;
        this.properties = properties;
    }

    /** Zamanlayıcının çalıştıracağı iş: transaction bittikten sonra da kullanılabilen düz bir kopya. */
    public record Claim(Long scheduleId, Long projectId, String name, Long suiteId, Long environmentId,
                        Map<String, String> variables) {

        // Değişken değerleri loglara düşmesin.
        @Override
        public String toString() {
            return "Claim[scheduleId=" + scheduleId + ", name=" + name + "]";
        }
    }

    @Transactional(readOnly = true)
    public List<ScheduleResponse> findAll(Long projectId) {
        ensureProjectExists(projectId);
        return scheduleRepository.findAllByProjectIdOrderByName(projectId).stream()
                .map(ScheduleResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ScheduleResponse findById(Long projectId, Long id) {
        return ScheduleResponse.from(getSchedule(projectId, id));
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

    public ScheduleResponse create(Long projectId, ScheduleRequest request) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new NotFoundException("Proje bulunamadı: " + projectId));
        String name = request.name().trim();
        if (scheduleRepository.existsByProjectIdAndName(projectId, name)) {
            throw new ConflictException("Bu projede bu isimde bir zamanlama zaten var: " + name);
        }
        RunSchedule schedule = new RunSchedule(project);
        apply(schedule, projectId, name, request);
        RunSchedule saved = scheduleRepository.save(schedule);
        auditService.record(projectId, AuditAction.CREATE, AuditTargetType.SCHEDULE, saved.getId(), name,
                describe(saved));
        return ScheduleResponse.from(saved);
    }

    public ScheduleResponse update(Long projectId, Long id, ScheduleRequest request) {
        RunSchedule schedule = getSchedule(projectId, id);
        String name = request.name().trim();
        if (scheduleRepository.existsByProjectIdAndNameAndIdNot(projectId, name, id)) {
            throw new ConflictException("Bu projede bu isimde bir zamanlama zaten var: " + name);
        }
        String oldName = schedule.getName();
        String oldSuite = schedule.getSuite().getName();
        String oldEnvironment = schedule.getEnvironment().getName();
        String oldCron = schedule.getCron();
        String oldZone = schedule.getTimeZone();
        boolean oldEnabled = schedule.isEnabled();
        apply(schedule, projectId, name, request);
        String changes = new Changes()
                .add("Ad", oldName, name)
                .add("Takım", oldSuite, schedule.getSuite().getName())
                .add("Ortam", oldEnvironment, schedule.getEnvironment().getName())
                .add("Cron", oldCron, schedule.getCron())
                .add("Saat dilimi", oldZone, schedule.getTimeZone())
                .add("Durum", onOff(oldEnabled), onOff(schedule.isEnabled()))
                .summary();
        auditService.record(projectId, AuditAction.UPDATE, AuditTargetType.SCHEDULE, id, name, changes);
        return ScheduleResponse.from(scheduleRepository.saveAndFlush(schedule));
    }

    public void delete(Long projectId, Long id) {
        RunSchedule schedule = getSchedule(projectId, id);
        scheduleRepository.delete(schedule);
        auditService.record(projectId, AuditAction.DELETE, AuditTargetType.SCHEDULE, id, schedule.getName(), null);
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
            return new Claim(schedule.getId(), schedule.getProject().getId(), schedule.getName(),
                    schedule.getSuite().getId(), schedule.getEnvironment().getId(), Map.copyOf(schedule.getVariables()));
        });
    }

    /** Çalışmanın sonucunu yazar. Zamanlama bu arada silindiyse sessizce geçer. */
    public void recordOutcome(Long scheduleId, Instant runAt, Long runId, ScheduleStatus status, String message) {
        scheduleRepository.findById(scheduleId).ifPresent(schedule ->
                schedule.recordOutcome(runAt, runId, status, truncate(message)));
    }

    /** İsteği doğrulayıp entity'ye yazar; sonraki çalışma anını da hesaplar. */
    private void apply(RunSchedule schedule, Long projectId, String name, ScheduleRequest request) {
        TestSuite suite = testSuiteRepository.findByIdAndProjectId(request.suiteId(), projectId)
                .orElseThrow(() -> new NotFoundException("Takım bulunamadı: " + request.suiteId()));
        Environment environment = environmentService.getEnvironment(projectId, request.environmentId());
        Variables.checkInput(request.variables());

        String cron = CronRules.normalize(request.cron());
        CronExpression expression = CronRules.parse(cron);
        ZoneId zone = CronRules.zone(zoneOrDefault(request.timeZone()));
        Instant now = Instant.now();
        CronRules.check(expression, zone, now, properties.minInterval());

        schedule.setName(name);
        schedule.setSuite(suite);
        schedule.setEnvironment(environment);
        schedule.setCron(cron);
        schedule.setTimeZone(zone.getId());
        schedule.setVariables(Map.copyOf(request.variables()));
        schedule.setEnabled(request.enabled());
        // Her kayıtta yeniden hesaplanır: cron değiştiyse eski zaman geçersiz, kapalıysa zaman yok.
        schedule.setNextRunAt(request.enabled() ? CronRules.next(expression, zone, now) : null);
    }

    private String zoneOrDefault(String timeZone) {
        return timeZone == null || timeZone.isBlank() ? properties.defaultTimeZone() : timeZone;
    }

    private static String describe(RunSchedule s) {
        return "Takım: " + s.getSuite().getName() + "; ortam: " + s.getEnvironment().getName() + "; cron: "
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

    private void ensureProjectExists(Long projectId) {
        if (!projectRepository.existsById(projectId)) {
            throw new NotFoundException("Proje bulunamadı: " + projectId);
        }
    }

    /** Zamanlama bu projeye ait değilse de "bulunamadı" sayılır. */
    private RunSchedule getSchedule(Long projectId, Long id) {
        ensureProjectExists(projectId);
        return scheduleRepository.findByIdAndProjectId(id, projectId)
                .orElseThrow(() -> new NotFoundException("Zamanlama bulunamadı: " + id));
    }
}
