package com.demir.testhub.history;

import java.time.Instant;
import java.util.List;

/**
 * Geçmiş listesindeki bir satır: sonucun ayrıntısı (istek/yanıt) olmadan özet.
 *
 * @param projectIds    çalıştırmanın dokunduğu projeler (çok projeli senaryo/takımda birden çok)
 * @param environmentId ortam silindiyse ya da birden çok ortam kullanıldıysa null; adı environmentName'de kalır
 * @param trigger       elle mi çalıştırıldı, zamanlayıcı mı başlattı
 */
public record RunSummaryResponse(
        Long id,
        List<Long> projectIds,
        RunKind kind,
        Long targetId,
        String targetName,
        Long environmentId,
        String environmentName,
        Instant startedAt,
        long durationMs,
        boolean passed,
        int passedCount,
        int totalCount,
        RunTrigger trigger
) {

    static RunSummaryResponse from(RunRecord record) {
        return new RunSummaryResponse(record.getId(), record.getProjectIds().stream().sorted().toList(),
                record.getKind(), record.getTargetId(), record.getTargetName(),
                record.getEnvironmentId(), record.getEnvironmentName(), record.getStartedAt(), record.getDurationMs(),
                record.isPassed(), record.getPassedCount(), record.getTotalCount(), record.getTrigger());
    }
}
