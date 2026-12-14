package com.demir.testhub.history;

import com.demir.testhub.project.Project;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * Bir çalıştırmanın kaydı. V8__run_history.sql içindeki "run_record" tablosu.
 *
 * Kayıt bir kez yazılır ve bir daha değişmez (geçmiş değiştirilmez); bu yüzden hiç setter yok,
 * tüm alanlar constructor'da verilir.
 */
@Entity
@Table(name = "run_record")
public class RunRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false, updatable = false)
    private Project project;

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
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String result;

    // V13'te eklendi. "trigger" SQL'de ayrılmış bir kelime olduğu için sütun adı triggered_by.
    @Enumerated(EnumType.STRING)
    @Column(name = "triggered_by", nullable = false, length = 20)
    private RunTrigger trigger;

    protected RunRecord() {
    }

    public RunRecord(Project project, RunKind kind, Long targetId, String targetName, Long environmentId,
                     String environmentName, Instant startedAt, long durationMs, boolean passed,
                     int passedCount, int totalCount, String result) {
        this(project, kind, targetId, targetName, environmentId, environmentName, startedAt, durationMs, passed,
                passedCount, totalCount, result, RunTrigger.MANUAL);
    }

    public RunRecord(Project project, RunKind kind, Long targetId, String targetName, Long environmentId,
                     String environmentName, Instant startedAt, long durationMs, boolean passed,
                     int passedCount, int totalCount, String result, RunTrigger trigger) {
        this.trigger = trigger;
        this.project = project;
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
    }

    public Long getId() {
        return id;
    }

    public Project getProject() {
        return project;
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
}
