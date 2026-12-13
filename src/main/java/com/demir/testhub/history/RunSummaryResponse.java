package com.demir.testhub.history;

import java.time.Instant;

/**
 * Geçmiş listesindeki bir satır: sonucun ayrıntısı (istek/yanıt) olmadan özet.
 *
 * @param environmentId ortam silindiyse null; adı environmentName'de kalır
 */
public record RunSummaryResponse(
        Long id,
        RunKind kind,
        Long targetId,
        String targetName,
        Long environmentId,
        String environmentName,
        Instant startedAt,
        long durationMs,
        boolean passed,
        int passedCount,
        int totalCount
) {

    static RunSummaryResponse from(RunRecord record) {
        return new RunSummaryResponse(record.getId(), record.getKind(), record.getTargetId(), record.getTargetName(),
                record.getEnvironmentId(), record.getEnvironmentName(), record.getStartedAt(), record.getDurationMs(),
                record.isPassed(), record.getPassedCount(), record.getTotalCount());
    }
}
