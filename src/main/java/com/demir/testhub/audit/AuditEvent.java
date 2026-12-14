package com.demir.testhub.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Denetim kaydının bir satırı. V9__audit_log.sql içindeki "audit_event" tablosu.
 *
 * Bir kez yazılır, asla değişmez (veritabanı da UPDATE/DELETE'i reddeder); bu yüzden setter yok.
 * Proje entity'si yerine yalnızca projectId tutulur: proje silinse de kayıt kalmalı (bkz. migration).
 */
@Entity
@Table(name = "audit_event")
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(nullable = false, updatable = false, length = 100)
    private String actor;

    @Column(updatable = false)
    private Long projectId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 30)
    private AuditAction action;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 30)
    private AuditTargetType targetType;

    @Column(updatable = false)
    private Long targetId;

    @Column(updatable = false, length = 200)
    private String targetName;

    @Column(updatable = false, length = 1000)
    private String details;

    protected AuditEvent() {
    }

    public AuditEvent(Instant occurredAt, String actor, Long projectId, AuditAction action,
                      AuditTargetType targetType, Long targetId, String targetName, String details) {
        this.occurredAt = occurredAt;
        this.actor = actor;
        this.projectId = projectId;
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
        this.targetName = targetName;
        this.details = details;
    }

    public Long getId() {
        return id;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public String getActor() {
        return actor;
    }

    public Long getProjectId() {
        return projectId;
    }

    public AuditAction getAction() {
        return action;
    }

    public AuditTargetType getTargetType() {
        return targetType;
    }

    public Long getTargetId() {
        return targetId;
    }

    public String getTargetName() {
        return targetName;
    }

    public String getDetails() {
        return details;
    }
}
