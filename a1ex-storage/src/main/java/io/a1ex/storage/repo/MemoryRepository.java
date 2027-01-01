package io.a1ex.storage.repo;

import com.fasterxml.jackson.core.type.TypeReference;
import io.a1ex.common.model.*;
import io.a1ex.common.util.JsonCodec;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public final class MemoryRepository {
    private final Jdbc jdbc;
    private final JdbcTable<MemoryItem> rows;

    public MemoryRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "memories",
                "id, layer, content, importance, confidence, tags, pinned, source_conversation_id, " +
                "embedding, access_count, last_accessed_at, created_at",
                MemoryRepository::read, v -> new Object[]{
                    v.id(), v.layer(), v.content(), v.importance(), v.confidence(), v.tags(), v.pinned(),
                    v.sourceConversationId(), v.embedding(), v.accessCount(), v.lastAccessedAt(),
                    v.createdAt()
                });
    }

    private static MemoryItem read(ResultSet r) throws SQLException {
        return new MemoryItem(
                r.getString("id"), MemoryLayer.valueOf(r.getString("layer")), r.getString("content"),
                r.getInt("importance"), r.getDouble("confidence"),
                JsonCodec.read(r.getString("tags"), new TypeReference<>() {}), r.getBoolean("pinned"),
                r.getString("source_conversation_id"), Jdbc.vector(r.getBytes("embedding")),
                r.getInt("access_count"), Jdbc.instant(r.getString("last_accessed_at")),
                Jdbc.instant(r.getString("created_at")));
    }

    public void save(MemoryItem value) {
        rows.save(value);
    }

    public Optional<MemoryItem> find(String id) {
        return rows.find(id);
    }

    public List<MemoryItem> list() {
        return rows.list("ORDER BY rowid");
    }

    public boolean contains(MemoryLayer layer, String content) {
        return !jdbc.query("SELECT 1 FROM memories WHERE layer=? AND content=? COLLATE NOCASE LIMIT 1",
                r -> r.getInt(1), layer, content).isEmpty();
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    public List<MemoryItem> search(MemoryLayer layer, String query) {
        return rows.list("""
                WHERE (? IS NULL OR layer = ?) AND instr(lower(content), lower(?)) > 0
                ORDER BY pinned DESC, importance DESC, created_at DESC
                """, layer, layer, query == null ? "" : query);
    }

    public boolean recordAccess(String id, Instant when) {
        return jdbc.update("UPDATE memories SET access_count = access_count + 1, last_accessed_at = ? WHERE id = ?",
                when, id) == 1;
    }
}
