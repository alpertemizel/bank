package com.demir.testhub.history;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditEvent;
import com.demir.testhub.audit.AuditEventRepository;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.CurrentActor;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Saklama süresi: süresi dolan çalıştırma kayıtları silinir, yenileri kalır, silme denetim kaydına "sistem"
 * olarak düşer. Gece 03:30'u beklememek için zamanlanmış metodu (purgeExpired) doğrudan çağırıyoruz.
 *
 * retention=30 bilerek BİRİMSİZ: 30 gün anlaşılmalı (30 milisaniye anlaşılsaydı her şey silinirdi).
 */
@SpringBootTest(properties = "testhub.history.retention=30")
@Import(TestcontainersConfiguration.class)
class RunHistoryRetentionTests {

    private final RunHistoryCleanup cleanup;
    private final HistoryProperties properties;
    private final RunRecordRepository runRecordRepository;
    private final ProjectRepository projectRepository;
    private final AuditEventRepository auditEventRepository;

    private Project project;

    @Autowired
    RunHistoryRetentionTests(RunHistoryCleanup cleanup, HistoryProperties properties,
                             RunRecordRepository runRecordRepository, ProjectRepository projectRepository,
                             AuditEventRepository auditEventRepository) {
        this.cleanup = cleanup;
        this.properties = properties;
        this.runRecordRepository = runRecordRepository;
        this.projectRepository = projectRepository;
        this.auditEventRepository = auditEventRepository;
    }

    @BeforeEach
    void setUp() {
        projectRepository.deleteAll();
        project = projectRepository.save(new Project("PayHub", null));
    }

    @Test
    void unitlessRetentionMeansDays() {
        assertThat(properties.retention()).isEqualTo(Duration.ofDays(30));
    }

    @Test
    void expiredRunsAreDeletedAndNewerOnesKept() {
        Instant now = Instant.now();
        RunRecord old = save("Eski", now.minus(Duration.ofDays(45)));
        RunRecord almostExpired = save("Sınırda", now.minus(Duration.ofDays(29)));
        RunRecord fresh = save("Yeni", now.minus(Duration.ofMinutes(5)));
        long lastAuditId = lastAuditId();

        cleanup.purgeExpired();

        assertThat(runRecordRepository.findAll()).extracting(RunRecord::getId)
                .containsExactlyInAnyOrder(almostExpired.getId(), fresh.getId())
                .doesNotContain(old.getId());

        // Silme denetim kaydına düşer: işlemi yapan kullanıcı değil, sistem.
        List<AuditEvent> purges = purgeEventsAfter(lastAuditId);
        assertThat(purges).hasSize(1);
        AuditEvent purge = purges.getFirst();
        assertThat(purge.getActor()).isEqualTo(CurrentActor.SYSTEM);
        assertThat(purge.getTargetType()).isEqualTo(AuditTargetType.RUN_HISTORY);
        assertThat(purge.getProjectId()).isNull();
        assertThat(purge.getDetails()).contains("30 gün").contains("1 çalıştırma kaydı silindi");
    }

    @Test
    void nothingExpiredMeansNoAuditEvent() {
        save("Yeni", Instant.now().minus(Duration.ofDays(1)));
        long lastAuditId = lastAuditId();

        cleanup.purgeExpired();

        assertThat(runRecordRepository.count()).isEqualTo(1);
        assertThat(purgeEventsAfter(lastAuditId)).isEmpty();
    }

    @Test
    void retentionShorterThanADayIsRejected() {
        // Yanlış yazılmış bir ayar ("1h", "0") uygulamayı açtırmamalı; sessizce geçmişi silmemeli.
        assertThatThrownBy(() -> new HistoryProperties(Duration.ofHours(1), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HistoryProperties(Duration.ZERO, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new HistoryProperties(null, null).retention()).isEqualTo(HistoryProperties.DEFAULT_RETENTION);
    }

    private RunRecord save(String name, Instant startedAt) {
        return runRecordRepository.save(new RunRecord(runRecordRepository.nextId(), project, RunKind.TEST, 1L, name, null, "DEV", startedAt,
                10, true, 1, 1, "{}"));
    }

    // Denetim tablosu yalnızca eklenebilir (silinemez); önceki testlerin satırları durur. Bu yüzden
    // "bu testten önceki son id"yi alıp yalnızca ondan sonra yazılanlara bakıyoruz.
    private long lastAuditId() {
        return auditEventRepository.findAll().stream().mapToLong(AuditEvent::getId).max().orElse(0);
    }

    private List<AuditEvent> purgeEventsAfter(long id) {
        return auditEventRepository.findAll().stream()
                .filter(e -> e.getId() > id && e.getAction() == AuditAction.PURGE)
                .toList();
    }
}
