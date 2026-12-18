package com.demir.testhub.history;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.project.ProjectRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;

/**
 * Çalıştırma geçmişi: kaydetme ve okuma.
 *
 * Kaydetme, dış istekler BİTTİKTEN sonra çağrılır; transaction yalnızca tek bir INSERT sürer
 * (çalıştırma servisleri bilerek @Transactional değil, bkz. RequestExecutor).
 */
@Service
public class RunHistoryService {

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

    public RunHistoryService(RunRecordRepository runRecordRepository, ProjectRepository projectRepository,
                             JsonMapper jsonMapper, AuditService auditService) {
        this.runRecordRepository = runRecordRepository;
        this.projectRepository = projectRepository;
        this.jsonMapper = jsonMapper;
        this.auditService = auditService;
    }

    /**
     * Çalıştırma BAŞLARKEN geçmiş kaydının numarasını ayırır; kayıt çalıştırma bitince bu numarayla yazılır
     * (record). Böylece {{run.id}} çalıştırma sürerken de bilinir: istekler "X-Correlation-Id: testhub-207" gibi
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

    @Transactional
    public Long record(NewRun run) {
        RunRecord record = new RunRecord(run.id(), run.projectId(), run.projectIds(), run.kind(), run.targetId(),
                run.targetName(), run.environmentId(), run.environmentName(), run.startedAt(), run.durationMs(),
                run.passed(), run.passedCount(), run.totalCount(), jsonMapper.writeValueAsString(run.result()),
                run.trigger());
        // saveAndFlush: INSERT hemen gönderilsin. Kopya satırı run_record'a yabancı anahtarla bağlı; çalıştırma
        // satırı veritabanına yazılmadan kopyası yazılamaz.
        Long id = runRecordRepository.saveAndFlush(record).getId();
        if (run.snapshot() != null) {
            runRecordRepository.insertSnapshot(id, jsonMapper.writeValueAsString(run.snapshot()));
        }
        // Denetim kaydı tek projeye bağlanabilir: çalıştırma tek projeye dokunduysa o, yoksa proje yok (null).
        Long auditProjectId = run.projectIds().size() == 1 ? run.projectIds().iterator().next() : null;
        // Her kayıtlı çalıştırma denetim kaydına da düşer, aynı transaction'da. Ayrıntılı sonuç burada
        // değil geçmişte (run_record); denetim kaydı yalnızca "kim, neyi, hangi ortamda çalıştırdı" der.
        String outcome = run.passed() ? "GEÇTİ" : "KALDI";
        String details = "Ortam: " + run.environmentName() + "; " + outcome + " (" + run.passedCount() + "/"
                + run.totalCount() + "); çalıştırma #" + id;
        if (run.trigger() == RunTrigger.SCHEDULE) {
            // Zamanlayıcının başlattığı çalıştırmada ortada bir kullanıcı yok; işlemi yapan "sistem".
            auditService.recordSystem(auditProjectId, AuditAction.RUN, targetType(run.kind()), run.targetId(),
                    run.targetName(), "Zamanlanmış; " + details);
        } else {
            auditService.record(auditProjectId, AuditAction.RUN, targetType(run.kind()), run.targetId(),
                    run.targetName(), details);
        }
        return id;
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
     */
    @Transactional(readOnly = true)
    public RunPageResponse list(Long projectId, RunKind kind, Long targetId, int page, int size) {
        if (projectId != null) {
            requireProject(projectId);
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
        Page<RunRecord> records = runRecordRepository.search(projectId, kind, targetId, pageable);
        return new RunPageResponse(records.map(RunSummaryResponse::from).getContent(), page, size,
                records.getTotalElements(), records.getTotalPages());
    }

    @Transactional(readOnly = true)
    public RunDetailResponse findById(Long id) {
        RunRecord record = runRecordRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Çalıştırma kaydı bulunamadı: " + id));
        return new RunDetailResponse(RunSummaryResponse.from(record), record.getResult());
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
