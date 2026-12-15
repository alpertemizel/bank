package com.demir.testhub.schedule;

import com.demir.testhub.environment.EnvironmentChoice;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Zamanlamanın API'deki görünümü.
 *
 * @param suiteId      takım zamanlamasında takım; senaryo zamanlamasında null (scenarioId için de tersi)
 * @param environments takımdaki/senaryodaki her proje için çalıştırılacak ortam
 * @param nextRunAt    bir sonraki çalışma; kapalıysa null
 * @param lastRunAt    son çalışma; hiç çalışmadıysa null
 * @param lastRunId    son çalışmanın geçmiş kaydı (GET /api/runs/{id}); takım hiç çalışamadıysa null
 * @param lastMessage  son çalışmada takım çalışamadıysa ya da erken durduysa nedeni
 */
public record ScheduleResponse(
        Long id,
        String name,
        Long suiteId,
        String suiteName,
        Long scenarioId,
        String scenarioName,
        List<EnvironmentChoice> environments,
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

    static ScheduleResponse from(RunSchedule s, List<EnvironmentChoice> environments) {
        var suite = s.getSuite();
        var scenario = s.getScenario();
        return new ScheduleResponse(s.getId(), s.getName(), suite == null ? null : suite.getId(),
                suite == null ? null : suite.getName(), scenario == null ? null : scenario.getId(),
                scenario == null ? null : scenario.getName(),
                environments, s.getCron(), s.getTimeZone(), s.getVariables(), s.isEnabled(), s.getNextRunAt(),
                s.getLastRunAt(), s.getLastRunId(), s.getLastStatus(), s.getLastMessage(), s.getCreatedAt(),
                s.getUpdatedAt());
    }
}
