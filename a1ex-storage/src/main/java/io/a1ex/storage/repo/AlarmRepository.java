package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public final class AlarmRepository {
    private final Jdbc jdbc;
    private final JdbcTable<Alarm> rows;

    public AlarmRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "alarms",
                "id, title, trigger_at, repeat_rule, note, sound_key, status, created_at",
                AlarmRepository::read, v -> new Object[]{
                    v.id(), v.title(), v.triggerAt(), v.repeatRule(), v.note(), v.soundKey(), v.status(), v.createdAt()
                });
    }

    private static Alarm read(ResultSet r) throws SQLException {
        return new Alarm(
                r.getString("id"), r.getString("title"), Jdbc.instant(r.getString("trigger_at")),
                r.getString("repeat_rule"), r.getString("note"), r.getString("sound_key"),
                r.getString("status"), Jdbc.instant(r.getString("created_at")));
    }

    public void save(Alarm value) {
        rows.save(value);
    }

    public Optional<Alarm> find(String id) {
        return rows.find(id);
    }

    public List<Alarm> list() {
        return rows.list("ORDER BY trigger_at");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    public List<Alarm> due(Instant now) {
        return rows.list("WHERE status IN ('ACTIVE', 'SNOOZED') AND trigger_at <= ? ORDER BY trigger_at", now);
    }

    public boolean advance(Alarm previous, Alarm next) {
        return jdbc.update("UPDATE alarms SET trigger_at=?,status=? WHERE id=? AND trigger_at=? AND status=?",
                next.triggerAt(), next.status(), previous.id(), previous.triggerAt(), previous.status()) == 1;
    }
}
