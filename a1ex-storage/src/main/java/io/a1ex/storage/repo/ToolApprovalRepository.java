package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public final class ToolApprovalRepository {
    private final Jdbc jdbc;
    private final JdbcTable<ToolApprovalRequest> rows;

    public ToolApprovalRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "tool_approvals",
                "id, run_id, conversation_id, call_id, tool_name, summary, arguments_json, risk_level, status, note, " +
                "created_at, resolved_at",
                ToolApprovalRepository::read, v -> new Object[]{
                    v.id(), v.runId(), v.conversationId(), v.callId(), v.toolName(), v.summary(), v.argumentsJson(),
                    v.riskLevel(), v.status(), v.note(), v.createdAt(), v.resolvedAt()
                });
    }

    private static ToolApprovalRequest read(ResultSet r) throws SQLException {
        return new ToolApprovalRequest(
                r.getString("id"), r.getString("run_id"), r.getString("conversation_id"), r.getString("call_id"),
                r.getString("tool_name"), r.getString("summary"), r.getString("arguments_json"),
                ToolRiskLevel.valueOf(r.getString("risk_level")),
                ApprovalStatus.valueOf(r.getString("status")), r.getString("note"),
                Jdbc.instant(r.getString("created_at")), Jdbc.instant(r.getString("resolved_at")));
    }

    public void save(ToolApprovalRequest value) {
        rows.save(value);
    }

    public Optional<ToolApprovalRequest> find(String id) {
        return rows.find(id);
    }

    public List<ToolApprovalRequest> list() {
        return rows.list("ORDER BY rowid");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    public List<ToolApprovalRequest> pending() {
        return rows.list("WHERE status = 'PENDING' ORDER BY created_at");
    }

    public boolean resolve(String id, ApprovalStatus status, String note, Instant when) {
        if (status == ApprovalStatus.PENDING) throw new IllegalArgumentException("Expected a decision");
        return jdbc.update("""
                UPDATE tool_approvals SET status = ?, note = ?, resolved_at = ?
                WHERE id = ? AND status = 'PENDING'
                """, status, note, when, id) == 1;
    }
}
