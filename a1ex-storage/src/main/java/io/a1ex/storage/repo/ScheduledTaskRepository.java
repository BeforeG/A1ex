package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public final class ScheduledTaskRepository {
    private final Jdbc jdbc;
    private final JdbcTable<ScheduledTask> rows;

    public ScheduledTaskRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "scheduled_tasks",
                "id, name, description, schedule_type, cron_expression, run_at, prompt, provider_id, " +
                "model_id, workspace_id, deliver_briefing, enabled, next_run_at, last_run_at, " +
                "last_run_status",
                ScheduledTaskRepository::read, v -> new Object[]{
                    v.id(), v.name(), v.description(), v.scheduleType(), v.cronExpression(), v.runAt(),
                    v.prompt(), v.providerId(), v.modelId(), v.workspaceId(), v.deliverBriefing(),
                    v.enabled(), v.nextRunAt(), v.lastRunAt(), v.lastRunStatus()
                });
    }

    private static ScheduledTask read(ResultSet r) throws SQLException {
        return new ScheduledTask(
                r.getString("id"), r.getString("name"), r.getString("description"),
                ScheduleType.valueOf(r.getString("schedule_type")), r.getString("cron_expression"),
                Jdbc.instant(r.getString("run_at")), r.getString("prompt"), r.getString("provider_id"),
                r.getString("model_id"), r.getString("workspace_id"), r.getBoolean("deliver_briefing"),
                r.getBoolean("enabled"), Jdbc.instant(r.getString("next_run_at")),
                Jdbc.instant(r.getString("last_run_at")), r.getString("last_run_status"));
    }

    public void save(ScheduledTask value) {
        rows.save(value);
    }

    public Optional<ScheduledTask> find(String id) {
        return rows.find(id);
    }

    public List<ScheduledTask> list() {
        return rows.list("ORDER BY rowid");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    public List<ScheduledTask> due(Instant now) {
        return rows.list("WHERE enabled = 1 AND next_run_at <= ? ORDER BY next_run_at", now);
    }
}
