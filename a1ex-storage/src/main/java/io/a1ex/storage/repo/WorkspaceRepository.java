package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class WorkspaceRepository {
    private final Jdbc jdbc;
    private final JdbcTable<Workspace> rows;

    public WorkspaceRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "workspaces",
                "id, name, root_path, description, default_approval_policy, last_opened_at",
                WorkspaceRepository::read, v -> new Object[]{
                    v.id(), v.name(), v.rootPath(), v.description(), v.approvalPolicy(), v.lastOpenedAt()
                });
    }

    private static Workspace read(ResultSet r) throws SQLException {
        return new Workspace(
                r.getString("id"), r.getString("name"), r.getString("root_path"),
                r.getString("description"),
                ApprovalPolicy.valueOf(r.getString("default_approval_policy")),
                Jdbc.instant(r.getString("last_opened_at")));
    }

    public void save(Workspace value) {
        rows.save(value);
    }

    public Optional<Workspace> find(String id) {
        return rows.find(id);
    }

    public List<Workspace> list() {
        return rows.list("ORDER BY rowid");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    public Optional<Workspace> findByRoot(String root) {
        return rows.list("WHERE root_path = ?", root).stream().findFirst();
    }
}
