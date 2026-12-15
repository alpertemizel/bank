package com.demir.testhub.schedule;

import com.demir.testhub.scenario.Scenario;
import com.demir.testhub.suite.TestSuite;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Zamanlanmış çalıştırma: "şu takımı (ya da senaryoyu), şu ortamlarda, şu cron'a göre çalıştır". V13__run_schedule.sql.
 * V17'den beri suite ile scenario'dan tam olarak biri dolu (veritabanında CHECK).
 * V14'ten beri projeye ait değil; takımdaki her proje için bir ortam saklar (run_schedule_environment).
 *
 * İki tür alan var:
 * - Kullanıcının girdikleri (ad, takım, ortam, cron, saat dilimi, değişkenler, açık/kapalı)
 * - Zamanlayıcının tuttukları (nextRunAt, last*). Bunları yalnızca ScheduleService değiştirir.
 */
@Entity
@Table(name = "run_schedule")
public class RunSchedule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String name;

    // İkisinden yalnızca biri dolu: takım zamanlamasında scenario, senaryo zamanlamasında suite boş kalır.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "suite_id")
    private TestSuite suite;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "scenario_id")
    private Scenario scenario;

    // Proje kimliği → o projenin ortam kimliği. @ElementCollection + Map: run_schedule_environment tablosunda
    // her satır bir eşleme; @MapKeyColumn haritanın anahtarının (proje) hangi sütunda durduğunu söyler.
    @ElementCollection
    @CollectionTable(name = "run_schedule_environment", joinColumns = @JoinColumn(name = "schedule_id"))
    @MapKeyColumn(name = "project_id")
    @Column(name = "environment_id", nullable = false)
    private Map<Long, Long> environments = new HashMap<>();

    @Column(nullable = false, length = 100)
    private String cron;

    @Column(nullable = false, length = 50)
    private String timeZone;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, String> variables;

    @Column(nullable = false)
    private boolean enabled;

    private Instant nextRunAt;

    private Instant lastRunAt;

    private Long lastRunId;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private ScheduleStatus lastStatus;

    @Column(length = 500)
    private String lastMessage;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    public RunSchedule() {
    }

    /** Son çalışmanın sonucunu yazar (bkz. ScheduleRunner). */
    void recordOutcome(Instant runAt, Long runId, ScheduleStatus status, String message) {
        this.lastRunAt = runAt;
        this.lastRunId = runId;
        this.lastStatus = status;
        this.lastMessage = message;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public TestSuite getSuite() {
        return suite;
    }

    public void setSuite(TestSuite suite) {
        this.suite = suite;
    }

    public Scenario getScenario() {
        return scenario;
    }

    public void setScenario(Scenario scenario) {
        this.scenario = scenario;
    }

    /** Ekranda ve denetim kaydında: "Takım: Gece regresyonu" ya da "Senaryo: Pet yaşam döngüsü". */
    public String targetLabel() {
        return suite != null ? "Test seti: " + suite.getName() : "Senaryo: " + scenario.getName();
    }

    public Map<Long, Long> getEnvironments() {
        return environments;
    }

    // Haritayı yenisiyle değiştirmek yerine içini güncelliyoruz (bkz. Scenario.setTestCaseIds).
    public void setEnvironments(Map<Long, Long> environments) {
        this.environments.clear();
        this.environments.putAll(environments);
    }

    public String getCron() {
        return cron;
    }

    public void setCron(String cron) {
        this.cron = cron;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public void setTimeZone(String timeZone) {
        this.timeZone = timeZone;
    }

    public Map<String, String> getVariables() {
        return variables;
    }

    public void setVariables(Map<String, String> variables) {
        this.variables = variables;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Instant getNextRunAt() {
        return nextRunAt;
    }

    public void setNextRunAt(Instant nextRunAt) {
        this.nextRunAt = nextRunAt;
    }

    public Instant getLastRunAt() {
        return lastRunAt;
    }

    public Long getLastRunId() {
        return lastRunId;
    }

    public ScheduleStatus getLastStatus() {
        return lastStatus;
    }

    public String getLastMessage() {
        return lastMessage;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
