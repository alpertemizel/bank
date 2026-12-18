package com.demir.testhub.history;

import java.time.Instant;
import java.util.List;

/**
 * Geçmiş listesindeki bir satır: sonucun ayrıntısı (istek/yanıt) olmadan özet.
 *
 * @param projectIds    çalıştırmanın dokunduğu projeler (çok projeli senaryo/takımda birden çok)
 * @param environmentId ortam silindiyse ya da birden çok ortam kullanıldıysa null; adı environmentName'de kalır
 * @param trigger       elle mi çalıştırıldı, zamanlayıcı mı, CI mı başlattı
 * @param rerunOf       tekrar edilen çalıştırmanın numarası; tekrar değilse (ya da asıl kayıt silindiyse) null
 * @param partial       test setinin yalnızca kalan testleri çalıştı; sonuç bütün seti anlatmaz
 * @param status        sürüyor mu, bitti mi, iptal mi edildi (V25, Faz 6a)
 * @param progress      yalnızca süren (RUNNING) çalıştırmada dolu; diğerlerinde null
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
        RunTrigger trigger,
        Long rerunOf,
        boolean partial,
        RunStatus status,
        Progress progress
) {

    /**
     * Süren çalıştırmanın ilerlemesi: "3/7 adım".
     *
     * @param cancelRequested "İptal"e basıldı; çalıştırma bir sonraki adımda duracak
     */
    public record Progress(int done, int total, String unit, boolean cancelRequested) {

        static Progress of(ActiveRun run) {
            RunProgress progress = run.progress();
            return new Progress(progress.done(), progress.total(), progress.unit(),
                    run.cancellation().isRequested());
        }
    }

    static RunSummaryResponse from(RunRecord record, Progress progress) {
        return new RunSummaryResponse(record.getId(), record.getProjectIds().stream().sorted().toList(),
                record.getKind(), record.getTargetId(), record.getTargetName(),
                record.getEnvironmentId(), record.getEnvironmentName(), record.getStartedAt(), record.getDurationMs(),
                record.isPassed(), record.getPassedCount(), record.getTotalCount(), record.getTrigger(),
                record.getRerunOf(), record.isPartial(), record.getStatus(), progress);
    }
}
