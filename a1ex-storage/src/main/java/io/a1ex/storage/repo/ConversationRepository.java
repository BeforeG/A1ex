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

public final class ConversationRepository {
    private final Jdbc jdbc;
    private final JdbcTable<Conversation> rows;

    public ConversationRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "conversations",
                "id, title, workspace_id, provider_id, model_id, persona_id, rag_collection_ids, " +
                "summary_text, summary_up_to_msg_id, estimated_tokens, compacted_count, archived, " +
                "created_at, updated_at, approval_policy, reasoning_effort",
                ConversationRepository::read, v -> new Object[]{
                    v.id(), v.title(), v.workspaceId(), v.providerId(), v.modelId(), v.personaId(),
                    v.ragCollectionIds(), v.summaryText(), v.summaryUpToMsgId(), v.estimatedTokens(),
                    v.compactedCount(), v.archived(), v.createdAt(), v.updatedAt(), v.approvalPolicy(), v.reasoningEffort()
                });
    }

    private static Conversation read(ResultSet r) throws SQLException {
        String policy = r.getString("approval_policy");
        String effort = r.getString("reasoning_effort");
        return new Conversation(
                r.getString("id"), r.getString("title"), r.getString("workspace_id"),
                r.getString("provider_id"), r.getString("model_id"), r.getString("persona_id"),
                JsonCodec.read(r.getString("rag_collection_ids"), new TypeReference<>() {}),
                r.getString("summary_text"), r.getString("summary_up_to_msg_id"),
                r.getInt("estimated_tokens"), r.getInt("compacted_count"), r.getBoolean("archived"),
                Jdbc.instant(r.getString("created_at")), Jdbc.instant(r.getString("updated_at")),
                policy == null ? null : RunApprovalPolicy.valueOf(policy),
                effort == null ? null : ReasoningEffort.valueOf(effort));
    }

    public void save(Conversation value) {
        rows.save(value);
    }

    public Optional<Conversation> find(String id) {
        return rows.find(id);
    }

    public List<Conversation> list() {
        return rows.list("ORDER BY updated_at DESC");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    public void touch(String id, int tokens, Instant when) {
        jdbc.update("UPDATE conversations SET estimated_tokens=?, updated_at=? WHERE id=?", tokens, when, id);
    }

    public boolean advanceSummary(Conversation previous, String summary, String throughId, int tokens) {
        return jdbc.update("""
                UPDATE conversations SET summary_text=?, summary_up_to_msg_id=?, estimated_tokens=?,
                    compacted_count=compacted_count+1 WHERE id=? AND compacted_count=?
                """, summary, throughId, tokens, previous.id(), previous.compactedCount()) == 1;
    }

    public List<Conversation> list(String workspaceId, boolean archived) {
        return rows.list("WHERE (? IS NULL OR workspace_id = ?) AND archived = ? ORDER BY updated_at DESC",
                workspaceId, workspaceId, archived);
    }

    public boolean compact(String id, String summary, String throughId, int tokens) {
        return jdbc.update("""
                UPDATE conversations SET summary_text = ?, summary_up_to_msg_id = ?,
                    estimated_tokens = ?, compacted_count = compacted_count + 1
                WHERE id = ? AND EXISTS (SELECT 1 FROM messages WHERE id = ? AND conversation_id = ?)
                """, summary, throughId, tokens, id, throughId, id) == 1;
    }
}
