package com.demir.testhub.schedule;

import com.demir.testhub.environment.Environment;
import com.demir.testhub.project.Project;
import com.demir.testhub.suite.TestSuite;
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
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;

/**
 * Zamanlanmış çalıştırma: "şu takımı, şu ortamda, şu cron'a göre çalıştır". V13__run_schedule.sql.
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

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false, updatable = false)
    private Project project;

    @Column(nullable = false, length = 200)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "suite_id", nullable = false)
    private TestSuite suite;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "environment_id", nullable = false)
    private Environment environment;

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

    protected RunSchedule() {
    }

    public RunSchedule(Project project) {
        this.project = project;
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

    public Project getProject() {
        return project;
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

    public Environment getEnvironment() {
        return environment;
    }

    public void setEnvironment(Environment environment) {
        this.environment = environment;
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
