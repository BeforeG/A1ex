package io.a1ex.storage.repo;

import io.a1ex.common.error.ResourceNotFoundException;
import io.a1ex.storage.SqliteDatabase;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public final class FileSnapshotRepository {
    public record Snapshot(String id, String path, Instant createdAt, long sizeBytes) {}

    // root_path has a NOCASE constraint. Match exactly even on case-sensitive file systems.
    private static final String OWNER = "(SELECT id FROM workspaces WHERE root_path = ? COLLATE BINARY)";
    private static final String SELECT = "SELECT * FROM file_snapshots WHERE workspace_id = " + OWNER;
    private final Jdbc jdbc;

    public FileSnapshotRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
    }

    private static Snapshot read(ResultSet row) throws SQLException {
        return new Snapshot(row.getString("id"), row.getString("path"),
                Jdbc.instant(row.getString("created_at")), row.getLong("size_bytes"));
    }

    public void save(Path root, Snapshot item) {
        int inserted = jdbc.update("""
                INSERT INTO file_snapshots(id, path, created_at, size_bytes, workspace_id)
                SELECT ?, ?, ?, ?, id FROM workspaces WHERE root_path = ? COLLATE BINARY
                """, item.id(), item.path(), item.createdAt(), item.sizeBytes(), root.toString());
        if (inserted == 0) throw new ResourceNotFoundException("Workspace not registered");
    }

    public Optional<Snapshot> find(Path root, String id) {
        return jdbc.query(SELECT + " AND id = ?", FileSnapshotRepository::read, root.toString(), id)
                .stream().findFirst();
    }

    public List<Snapshot> list(Path root, String path) {
        String order = " ORDER BY created_at DESC, rowid DESC";
        return path == null
                ? jdbc.query(SELECT + order + " LIMIT 100", FileSnapshotRepository::read, root.toString())
                : jdbc.query(SELECT + " AND path = ?" + order, FileSnapshotRepository::read, root.toString(), path);
    }
}
