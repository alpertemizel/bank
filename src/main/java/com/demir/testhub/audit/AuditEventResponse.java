package com.demir.testhub.audit;

import java.time.Instant;

/** Denetim kaydı listesindeki bir satır. */
public record AuditEventResponse(
        Long id,
        Instant occurredAt,
        String actor,
        Long projectId,
        AuditAction action,
        AuditTargetType targetType,
        Long targetId,
        String targetName,
        String details
) {

    static AuditEventResponse from(AuditEvent event) {
        return new AuditEventResponse(event.getId(), event.getOccurredAt(), event.getActor(), event.getProjectId(),
                event.getAction(), event.getTargetType(), event.getTargetId(), event.getTargetName(),
                event.getDetails());
    }
}
