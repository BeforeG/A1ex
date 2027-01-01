package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class BriefingRepository {
    private final Jdbc jdbc;
    private final JdbcTable<Briefing> rows;

    public BriefingRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "briefings",
                "id, task_id, title, category, content_markdown, unread, pinned, created_at",
                BriefingRepository::read, v -> new Object[]{
                    v.id(), v.taskId(), v.title(), v.category(), v.contentMarkdown(), v.unread(), v.pinned(),
                    v.createdAt()
                });
    }

    private static Briefing read(ResultSet r) throws SQLException {
        return new Briefing(
                r.getString("id"), r.getString("task_id"), r.getString("title"), r.getString("category"),
                r.getString("content_markdown"), r.getBoolean("unread"), r.getBoolean("pinned"),
                Jdbc.instant(r.getString("created_at")));
    }

    public void save(Briefing value) {
        rows.save(value);
    }

    public Optional<Briefing> find(String id) {
        return rows.find(id);
    }

    public List<Briefing> list() {
        return rows.list("ORDER BY pinned DESC, created_at DESC");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    public List<Briefing> inbox(boolean unreadOnly) {
        return rows.list("WHERE unread >= ? ORDER BY pinned DESC, created_at DESC", unreadOnly);
    }
}
