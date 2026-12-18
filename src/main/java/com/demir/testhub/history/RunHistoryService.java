package com.demir.testhub.history;

import com.demir.testhub.access.AccessService;
import com.demir.testhub.access.Permission;
import com.demir.testhub.access.ProjectScope;
import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.limits.Cancellation;
import com.demir.testhub.project.ProjectRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Çalıştırma geçmişi: kaydetme, okuma ve iptal.
 *
 * Kayıt iki kısa transaction'da yazılır (Faz 6a): çalıştırma başlarken "RUNNING" (begin), bitince sonucuyla
 * (finish). Dış istekler sürerken transaction açık DEĞİLDİR (çalıştırma servisleri bilerek @Transactional değil,
 * bkz. RequestExecutor); bunları sırayla çağıran RunLauncher'dır.
 */
@Service
public class RunHistoryService {

    private static final Logger log = LoggerFactory.getLogger(RunHistoryService.class);

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    // En yeni önce. startedAt eşitse (aynı milisaniye) id ile sıra yine kararlı kalsın.
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("startedAt"), Sort.Order.desc("id"));

    private final RunRecordRepository runRecordRepository;
    private final ProjectRepository projectRepository;
    // Spring Boot'un HTTP yanıtları için kullandığı JSON çeviricisi. Aynısını kullanıyoruz ki saklanan
    // JSON, ekrana dönen JSON'la birebir aynı biçimde olsun (tarih biçimi, alan adları...).
    private final JsonMapper jsonMapper;
    private final AuditService auditService;
    private final ActiveRuns activeRuns;
    private final AccessService accessService;

    public RunHistoryService(RunRecordRepository runRecordRepository, ProjectRepository projectRepository,
                             JsonMapper jsonMapper, AuditService auditService, ActiveRuns activeRuns,
                             AccessService accessService) {
        this.runRecordRepository = runRecordRepository;
        this.projectRepository = projectRepository;
        this.jsonMapper = jsonMapper;
        this.auditService = auditService;
        this.activeRuns = activeRuns;
        this.accessService = accessService;
    }

    /**
     * Çalıştırma BAŞLARKEN geçmiş kaydının numarasını ayırır; kayıt bu numarayla yazılır (begin). Böylece
     * {{run.id}} çalıştırma sürerken de bilinir: istekler "X-Correlation-Id: testhub-207" gibi
     * bir başlık taşıyabilir, geçmişteki #207 ile hedef servisin logları eşleşir.
     *
     * Çalıştırma yarıda hata verirse (ör. 400) ayrılan numara kullanılmaz; numaralarda boşluk olur, sorun değil
     * (PostgreSQL dizileri zaten geri sarılmaz).
     *
     * readOnly DEĞİL: nextval() salt okunur transaction'da çalışmaz.
     */
    @Transactional
    public long reserveId() {
        return runRecordRepository.nextId();
    }

    /**
     * Çalıştırma başladı (Faz 6a): kayıt "RUNNING" olarak, sonuçsuz yazılır; anlık görüntü de şimdi. Böylece süren
     * çalıştırma geçmişte görünür, ilerlemesi izlenir, iptal edilebilir. Çağıran: RunLauncher.
     */
    @Transactional
    public void begin(NewRun run) {
        // saveAndFlush: INSERT hemen gönderilsin. Kopya satırı run_record'a yabancı anahtarla bağlı; çalıştırma
        // satırı veritabanına yazılmadan kopyası yazılamaz.
        runRecordRepository.saveAndFlush(RunRecord.running(run));
        if (run.snapshot() != null) {
            runRecordRepository.insertSnapshot(run.id(), jsonMapper.writeValueAsString(run.snapshot()));
        }
    }

    /**
     * Çalıştırma bitti: sonucu ve son durumu (COMPLETED, CANCELLED ya da kapanışta INTERRUPTED) yazılır, denetim
     * kaydına düşer. Çağıran: RunLauncher.
     *
     * Kayıt bulunamazsa (çalıştırma sürerken tek testin API'si silindi; kayıt projeyle birlikte silinir) yazacak
     * bir şey yoktur; hata değil.
     */
    @Transactional
    public void finish(NewRun run, RunStatus status, RunOutcome outcome) {
        RunRecord record = runRecordRepository.findById(run.id()).orElse(null);
        if (record == null) {
            log.warn("Çalıştırma #{} bitti ama kaydı yok (API'si silinmiş olabilir); sonuç yazılmadı", run.id());
            return;
        }
        record.finish(status, outcome.durationMs(), outcome.passed(), outcome.passedCount(), outcome.totalCount(),
                jsonMapper.writeValueAsString(outcome.result()));
        String verdict = status == RunStatus.COMPLETED ? (outcome.passed() ? "GEÇTİ" : "KALDI") : status.label();
        auditRun(run, verdict + " (" + outcome.passedCount() + "/" + outcome.totalCount() + ")");
    }

    /**
     * Çalıştırma beklenmeyen bir hatayla yarıda kaldı (bir hata/bug, ya da veritabanına yazılamadı): sonuçsuz
     * INTERRUPTED. Sonuç yazılamasa da kayıt "sürüyor" görünmesin.
     */
    @Transactional
    public void interrupt(NewRun run, long durationMs) {
        runRecordRepository.findById(run.id()).ifPresent(record -> {
            record.finish(RunStatus.INTERRUPTED, durationMs, false, 0, run.totalCount(), null);
            auditRun(run, RunStatus.INTERRUPTED.label() + " (beklenmeyen hata)");
        });
    }

    // Her çalıştırma denetim kaydına da düşer, aynı transaction'da. Ayrıntılı sonuç burada değil geçmişte
    // (run_record); denetim kaydı yalnızca "kim, neyi, hangi ortamda çalıştırdı" der.
    private void auditRun(NewRun run, String outcome) {
        String details = "Ortam: " + run.environmentName() + "; " + outcome + "; çalıştırma #" + run.id();
        RunOrigin origin = run.origin();
        if (origin.rerunOf() != null) {
            details += (origin.partial() ? "; kalan testler, #" : "; yeniden çalıştırma, #") + origin.rerunOf();
        }
        if (origin.trigger() == RunTrigger.CI) {
            details = "CI; " + details;
        }
        if (origin.trigger() == RunTrigger.SCHEDULE) {
            // Zamanlayıcının başlattığı çalıştırmada ortada bir kullanıcı yok; işlemi yapan "sistem".
            auditService.recordSystem(run.auditProjectId(), AuditAction.RUN, targetType(run.kind()), run.targetId(),
                    run.targetName(), "Zamanlanmış; " + details);
        } else {
            auditService.record(run.auditProjectId(), AuditAction.RUN, targetType(run.kind()), run.targetId(),
                    run.targetName(), details);
        }
    }

    /**
     * Açılışta: hâlâ "RUNNING" görünen kayıtlar önceki çalışmadan kalmıştır (uygulama çalıştırma sürerken kapandı ya
     * da çöktü); onları yürüten thread artık yok. INTERRUPTED yapılır ki sonsuza dek "sürüyor" görünmesinler.
     *
     * @return işaretlenen kayıt sayısı
     */
    @Transactional
    public int interruptLeftovers() {
        return runRecordRepository.interruptRunning();
    }

    /**
     * İptal ister (Faz 6a). Çalıştırma hemen durmaz: sürmekte olan istek biter, sıradaki adım/iterasyon/test
     * çalıştırılmaz, temizlik adımları yine çalışır. Bu yüzden yanıtta durum hâlâ RUNNING olabilir;
     * progress.cancelRequested true'dur. İkinci kez istenirse yine aynı yanıt döner, denetim kaydı bir kez yazılır.
     *
     * @throws NotFoundException kayıt yoksa
     * @throws ConflictException çalıştırma zaten bittiyse ya da bu sunucuda çalışmıyorsa
     */
    @Transactional
    public RunSummaryResponse cancel(Long id) {
        RunRecord record = runRecordRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Çalıştırma kaydı bulunamadı: " + id));
        if (record.getStatus() != RunStatus.RUNNING) {
            throw new ConflictException("Çalıştırma #" + id + " zaten bitmiş (" + record.getStatus().label()
                    + "); iptal edilecek bir şey yok.");
        }
        ActiveRun active = activeRuns.find(id).orElseThrow(() -> new ConflictException("Çalıştırma #" + id
                + " bu sunucuda çalışmıyor (sunucu yeniden başlatılmış olabilir); iptal edilemedi."));
        if (active.cancellation().cancel(Cancellation.Cause.USER)) {
            Long projectId = record.getProjectIds().size() == 1 ? record.getProjectIds().iterator().next() : null;
            auditService.record(projectId, AuditAction.CANCEL, targetType(record.getKind()), record.getTargetId(),
                    record.getTargetName(), "Çalıştırma #" + id + " iptal edildi");
            log.info("Çalıştırma #{} için iptal istendi ('{}')", id, record.getTargetName());
        }
        return summary(record);
    }

    /** Listedeki/ayrıntıdaki özet; süren çalıştırmaya bellekteki ilerlemesi eklenir. */
    private RunSummaryResponse summary(RunRecord record) {
        RunSummaryResponse.Progress progress = record.getStatus() != RunStatus.RUNNING ? null
                : activeRuns.find(record.getId()).map(RunSummaryResponse.Progress::of).orElse(null);
        return RunSummaryResponse.from(record, progress);
    }

    private static AuditTargetType targetType(RunKind kind) {
        return switch (kind) {
            case TEST -> AuditTargetType.TEST_CASE;
            case SCENARIO -> AuditTargetType.SCENARIO;
            case SUITE -> AuditTargetType.TEST_SUITE;
        };
    }

    /**
     * @param projectId null: tüm projeler. Verilirse bu projeye dokunan çalıştırmalar (çok projeli senaryolar dahil).
     * @param kind     null: tüm türler
     * @param targetId belirli bir test/senaryo/takımın geçmişi; kind de verilmeli (id'ler türler arasında çakışır)
     * @param status   null: hepsi. RUNNING: şu an sürenler.
     */
    @Transactional(readOnly = true)
    public RunPageResponse list(Long projectId, RunKind kind, Long targetId, RunStatus status, int page, int size) {
        if (projectId != null) {
            requireProject(projectId);
            accessService.require(List.of(projectId), Permission.VIEW);
        }
        if (targetId != null && kind == null) {
            throw new BadRequestException("targetId ile birlikte kind de verilmeli (TEST, SCENARIO ya da SUITE)");
        }
        if (page < 0) {
            throw new BadRequestException("Sayfa numarası 0 ya da daha büyük olmalı");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("Sayfa boyutu 1 ile " + MAX_PAGE_SIZE + " arasında olmalı");
        }

        Pageable pageable = PageRequest.of(page, size, NEWEST_FIRST);
        ProjectScope visible = accessService.visibleProjects();
        Page<RunRecord> records = runRecordRepository.search(projectId, kind, targetId, status,
                visible.all(), visible.idsForQuery(), pageable);
        return new RunPageResponse(records.map(this::summary).getContent(), page, size,
                records.getTotalElements(), records.getTotalPages());
    }

    /** Sürerken (RUNNING) result null'dır; summary.progress ilerlemeyi söyler. */
    @Transactional(readOnly = true)
    public RunDetailResponse findById(Long id) {
        RunRecord record = runRecordRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Çalıştırma kaydı bulunamadı: " + id));
        return new RunDetailResponse(summary(record), record.getResult());
    }

    /**
     * Çalıştırmanın anlık görüntüsü (V24) ve aynı hedefin bir önceki kopyalı çalıştırması. Ekran ikisini
     * karşılaştırıp "önceki çalıştırmadan bu yana ne değişti?" sorusunu yanıtlar.
     *
     * @throws NotFoundException çalıştırma kaydı yoksa. Kayıt var ama kopyası yoksa (V24'ten önceki çalıştırma)
     *                           hata değil: snapshot null döner.
     */
    @Transactional(readOnly = true)
    public RunSnapshotResponse findSnapshot(Long id) {
        RunRecord record = runRecordRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Çalıştırma kaydı bulunamadı: " + id));
        String snapshot = runRecordRepository.findSnapshot(id).orElse(null);
        RunRecord previous = runRecordRepository.findPreviousWithSnapshot(record.getKind().name(),
                        record.getTargetId(), record.getStartedAt(), id)
                .flatMap(runRecordRepository::findById)
                // Önceki çalıştırma, kullanıcının göremediği bir API'ye de dokunmuş olabilir.
                .filter(r -> accessService.visibleProjects().covers(r.getProjectIds()))
                .orElse(null);
        return new RunSnapshotResponse(id, previous == null ? null : previous.getId(),
                previous == null ? null : previous.getStartedAt(), snapshot);
    }

    /**
     * Saklama süresi dolan kayıtları siler (bkz. RunHistoryCleanup). Silme ve denetim satırı aynı
     * transaction'da: ya ikisi birden olur ya hiçbiri.
     *
     * @param cutoff    bu andan ÖNCE başlamış çalıştırmalar silinir
     * @param retention denetim kaydına yazmak için ayarlı saklama süresi
     * @return silinen kayıt sayısı
     */
    @Transactional
    public int purgeOlderThan(Instant cutoff, Duration retention) {
        int deleted = runRecordRepository.deleteStartedBefore(cutoff);
        // Hiçbir şey silinmediyse her gece boş bir denetim satırı yazmıyoruz.
        if (deleted > 0) {
            auditService.recordSystem(null, AuditAction.PURGE, AuditTargetType.RUN_HISTORY, null,
                    "Çalıştırma geçmişi", "Saklama süresi " + describe(retention) + "; " + cutoff + " öncesi "
                            + deleted + " çalıştırma kaydı silindi");
        }
        return deleted;
    }

    private static String describe(Duration retention) {
        return retention.toHours() % 24 == 0 ? retention.toDays() + " gün" : retention.toHours() + " saat";
    }

    private void requireProject(Long projectId) {
        if (!projectRepository.existsById(projectId)) {
            throw new NotFoundException("API bulunamadı: " + projectId);
        }
    }
}
