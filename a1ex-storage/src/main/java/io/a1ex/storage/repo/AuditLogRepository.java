package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.common.util.SecretMasker;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class AuditLogRepository {
    private final Jdbc jdbc;
    private final JdbcTable<AuditLogEntry> rows;

    public AuditLogRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "audit_logs",
                "id, action, resource, details, success, created_at",
                AuditLogRepository::read, v -> new Object[]{
                    v.id(), SecretMasker.redact(v.action()), SecretMasker.redact(v.resource()),
                    SecretMasker.redact(v.details()), v.success(), v.createdAt()
                });
    }

    private static AuditLogEntry read(ResultSet r) throws SQLException {
        return new AuditLogEntry(
                r.getString("id"), r.getString("action"), r.getString("resource"), r.getString("details"),
                r.getBoolean("success"), Jdbc.instant(r.getString("created_at")));
    }

    public void save(AuditLogEntry value) {
        rows.save(value);
    }

    public Optional<AuditLogEntry> find(String id) {
        return rows.find(id);
    }

    public List<AuditLogEntry> list() {
        return rows.list("ORDER BY created_at DESC");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    public List<AuditLogEntry> recent(int limit) {
        if (limit < 1) throw new IllegalArgumentException("Expected a positive limit");
        return rows.list("ORDER BY created_at DESC, rowid DESC LIMIT ?", limit);
    }
}
