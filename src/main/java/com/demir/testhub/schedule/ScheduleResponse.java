package com.demir.testhub.schedule;

import java.time.Instant;
import java.util.Map;

/**
 * Zamanlamanın API'deki görünümü.
 *
 * @param nextRunAt   bir sonraki çalışma; kapalıysa null
 * @param lastRunAt   son çalışma; hiç çalışmadıysa null
 * @param lastRunId   son çalışmanın geçmiş kaydı (GET .../runs/{id}); takım hiç çalışamadıysa null
 * @param lastMessage son çalışmada takım çalışamadıysa ya da erken durduysa nedeni
 */
public record ScheduleResponse(
        Long id,
        Long projectId,
        String name,
        Long suiteId,
        String suiteName,
        Long environmentId,
        String environmentName,
        String cron,
        String timeZone,
        Map<String, String> variables,
        boolean enabled,
        Instant nextRunAt,
        Instant lastRunAt,
        Long lastRunId,
        ScheduleStatus lastStatus,
        String lastMessage,
        Instant createdAt,
        Instant updatedAt
) {

    static ScheduleResponse from(RunSchedule s) {
        return new ScheduleResponse(s.getId(), s.getProject().getId(), s.getName(), s.getSuite().getId(),
                s.getSuite().getName(), s.getEnvironment().getId(), s.getEnvironment().getName(), s.getCron(),
                s.getTimeZone(), s.getVariables(), s.isEnabled(), s.getNextRunAt(), s.getLastRunAt(),
                s.getLastRunId(), s.getLastStatus(), s.getLastMessage(), s.getCreatedAt(), s.getUpdatedAt());
    }
}
