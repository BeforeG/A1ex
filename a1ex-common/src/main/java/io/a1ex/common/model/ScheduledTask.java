package io.a1ex.common.model;

import java.time.Instant;

public record ScheduledTask(
        String id,
        String name,
        String description,
        ScheduleType scheduleType,
        String cronExpression,
        Instant runAt,
        String prompt,
        String providerId,
        String modelId,
        String workspaceId,
        boolean deliverBriefing,
        boolean enabled,
        Instant nextRunAt,
        Instant lastRunAt,
        String lastRunStatus) {
    @com.fasterxml.jackson.annotation.JsonProperty
    public String lastStatus() { return lastRunStatus; }
}
