package io.a1ex.storage.repo;

import com.fasterxml.jackson.core.type.TypeReference;
import io.a1ex.common.model.*;
import io.a1ex.common.util.JsonCodec;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class MessageRepository {
    private final Jdbc jdbc;
    private final JdbcTable<ChatMessage> rows;

    public MessageRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "messages",
                "id, conversation_id, role, content, thinking, tool_calls, citations, prompt_tokens, " +
                "completion_tokens, created_at",
                MessageRepository::read, v -> new Object[]{
                    v.id(), v.conversationId(), v.role(), v.content(), v.thinking(), v.toolCalls(),
                    v.citations(), v.promptTokens(), v.completionTokens(), v.createdAt()
                });
    }

    private static ChatMessage read(ResultSet r) throws SQLException {
        return new ChatMessage(
                r.getString("id"), r.getString("conversation_id"),
                MessageRole.valueOf(r.getString("role")), r.getString("content"), r.getString("thinking"),
                JsonCodec.read(r.getString("tool_calls"), new TypeReference<>() {}),
                JsonCodec.read(r.getString("citations"), new TypeReference<>() {}),
                r.getInt("prompt_tokens"), r.getInt("completion_tokens"),
                Jdbc.instant(r.getString("created_at")));
    }

    public void save(ChatMessage value) {
        rows.save(value);
    }

    public Optional<ChatMessage> find(String id) {
        return rows.find(id);
    }

    public List<ChatMessage> list() {
        return rows.list("ORDER BY created_at, rowid");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    public List<ChatMessage> forConversation(String id) {
        return rows.list("WHERE conversation_id = ? ORDER BY created_at, rowid", id);
    }
}
