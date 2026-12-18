package com.demir.testhub.history;

import com.demir.testhub.project.Project;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

/**
 * Bir çalıştırmanın kaydı. V8__run_history.sql içindeki "run_record" tablosu.
 *
 * Kayıt çalıştırma başlarken "RUNNING" olarak yazılır (V25, Faz 6a) ve bittiğinde bir kez finish() ile sonucu
 * eklenir; ondan sonra bir daha değişmez (geçmiş değiştirilmez). Bu yüzden setter yok: tek değişiklik finish().
 *
 * id'yi veritabanı INSERT anında ÜRETMEZ (@GeneratedValue yok): çalıştırma başlarken RunHistoryService.reserveId
 * ile ayrılır ve {{run.id}} olarak isteklerde kullanılabilir (V19, Faz 2). Persistable: Spring Data'ya "bu nesne
 * yeni mi?" sorusunun cevabını biz veriyoruz. Yoksa id'si dolu nesneyi "veritabanında var" sanıp önce SELECT atar.
 */
@Entity
@Table(name = "run_record")
public class RunRecord implements Persistable<Long> {

    @Id
    private Long id;

    // @Transient: sütun değil, yalnızca bellekte. Yeni oluşturulan nesne true; veritabanından okunan ya da
    // kaydedilen nesne false (@PostLoad / @PostPersist).
    @Transient
    private boolean isNew = true;

    // Yalnızca tek test çalıştırmasında dolu (V14). Proje silinince bu kayıtlar da silinir (ON DELETE CASCADE).
    @Column(name = "project_id", updatable = false)
    private Long projectId;

    // Çalıştırmanın dokunduğu projeler (run_record_project). Çok projeli senaryo/takımda birden çok olur;
    // geçmiş ve dashboard "bu projeyle ilgili çalıştırmalar" filtresini buradan yapar.
    @ElementCollection
    @CollectionTable(name = "run_record_project", joinColumns = @JoinColumn(name = "run_id"))
    @Column(name = "project_id", nullable = false)
    private Set<Long> projectIds = new HashSet<>();

    // EnumType.STRING: veritabanına "SUITE" gibi adıyla yazılır. Varsayılan (ORDINAL) sıra numarası yazardı;
    // enum'a yeni bir değer eklenip sıra değişince eski kayıtlar yanlış okunurdu.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RunKind kind;

    @Column(nullable = false)
    private Long targetId;

    @Column(nullable = false, length = 200)
    private String targetName;

    // Ortamı entity olarak değil yalnızca kimliğiyle tutuyoruz: ortam silinince veritabanı bu alanı
    // NULL yapar (ON DELETE SET NULL); geçmiş ekranı da ortamın adını environmentName'den okur.
    private Long environmentId;

    @Column(nullable = false, length = 50)
    private String environmentName;

    @Column(nullable = false)
    private Instant startedAt;

    @Column(nullable = false)
    private long durationMs;

    @Column(nullable = false)
    private boolean passed;

    @Column(nullable = false)
    private int passedCount;

    @Column(nullable = false)
    private int totalCount;

    // Hazır (maskelenmiş) JSON metni. Alan türü String olduğu için Hibernate metni olduğu gibi JSONB
    // sütununa yazar; okurken de geri metin olarak verir. JSON'a çeviriyi RunHistoryService yapar.
    // Çalıştırma sürerken (RUNNING) ve yarıda kalınca (INTERRUPTED) null olabilir.
    @JdbcTypeCode(SqlTypes.JSON)
    private String result;

    // V25 (Faz 6a): çalıştırma sürüyor mu, bitti mi, iptal mi edildi?
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RunStatus status;

    // V13'te eklendi. "trigger" SQL'de ayrılmış bir kelime olduğu için sütun adı triggered_by.
    @Enumerated(EnumType.STRING)
    @Column(name = "triggered_by", nullable = false, length = 20)
    private RunTrigger trigger;

    // V27 (Faz 6b): bu çalıştırma hangisinin tekrarı (asıl kayıt silinirse null) ve yalnızca kalan testler mi çalıştı.
    @Column(name = "rerun_of", updatable = false)
    private Long rerunOf;

    @Column(name = "partial", nullable = false, updatable = false)
    private boolean partial;

    protected RunRecord() {
    }

    /** Tek projeli, elle başlatılmış bir çalıştırma (testlerde kısa yol). */
    public RunRecord(long id, Project project, RunKind kind, Long targetId, String targetName, Long environmentId,
                     String environmentName, Instant startedAt, long durationMs, boolean passed,
                     int passedCount, int totalCount, String result) {
        this(id, project.getId(), Set.of(project.getId()), kind, targetId, targetName, environmentId, environmentName,
                startedAt, durationMs, passed, passedCount, totalCount, result, RunTrigger.MANUAL);
    }

    public RunRecord(long id, Long projectId, Set<Long> projectIds, RunKind kind, Long targetId, String targetName,
                     Long environmentId, String environmentName, Instant startedAt, long durationMs, boolean passed,
                     int passedCount, int totalCount, String result, RunTrigger trigger) {
        this.id = id;
        this.trigger = trigger;
        this.projectId = projectId;
        this.projectIds.addAll(projectIds);
        this.kind = kind;
        this.targetId = targetId;
        this.targetName = targetName;
        this.environmentId = environmentId;
        this.environmentName = environmentName;
        this.startedAt = startedAt;
        this.durationMs = durationMs;
        this.passed = passed;
        this.passedCount = passedCount;
        this.totalCount = totalCount;
        this.result = result;
        this.status = RunStatus.COMPLETED;
    }

    /** Başlayan çalıştırmanın kaydı: durum RUNNING, sonuç yok; geçen 0, toplam baştan bilinen. */
    public static RunRecord running(NewRun run) {
        RunRecord record = new RunRecord(run.id(), run.projectId(), run.projectIds(), run.kind(), run.targetId(),
                run.targetName(), run.environmentId(), run.environmentName(), run.startedAt(), 0, false, 0,
                run.totalCount(), null, run.origin().trigger());
        record.rerunOf = run.origin().rerunOf();
        record.partial = run.origin().partial();
        record.status = RunStatus.RUNNING;
        return record;
    }

    /**
     * Çalıştırma bitti: sonucu ve son durumu yazılır. Bir kez çağrılır; değişiklik transaction sonunda Hibernate
     * tarafından UPDATE olarak gönderilir ("dirty checking": okunan nesnede değişen alanları kendisi fark eder).
     */
    void finish(RunStatus status, long durationMs, boolean passed, int passedCount, int totalCount, String result) {
        this.status = status;
        this.durationMs = durationMs;
        this.passed = passed;
        this.passedCount = passedCount;
        this.totalCount = totalCount;
        this.result = result;
    }

    @Override
    public Long getId() {
        return id;
    }

    /** Spring Data save() bunu sorar: true ise doğrudan INSERT (persist), false ise birleştirme (merge). */
    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    public Long getProjectId() {
        return projectId;
    }

    public Set<Long> getProjectIds() {
        return projectIds;
    }

    public RunKind getKind() {
        return kind;
    }

    public Long getTargetId() {
        return targetId;
    }

    public String getTargetName() {
        return targetName;
    }

    public Long getEnvironmentId() {
        return environmentId;
    }

    public String getEnvironmentName() {
        return environmentName;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public boolean isPassed() {
        return passed;
    }

    public int getPassedCount() {
        return passedCount;
    }

    public int getTotalCount() {
        return totalCount;
    }

    public String getResult() {
        return result;
    }

    public RunTrigger getTrigger() {
        return trigger;
    }

    public Long getRerunOf() {
        return rerunOf;
    }

    public boolean isPartial() {
        return partial;
    }

    public RunStatus getStatus() {
        return status;
    }
}
