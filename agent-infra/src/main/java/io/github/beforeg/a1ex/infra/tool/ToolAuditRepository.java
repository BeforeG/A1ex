package io.github.beforeg.a1ex.infra.tool;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;

/** {@code tool_audit} 表：记录每次工具调用是谁、用什么参数、被允许还是拒绝、结果如何。 */
public final class ToolAuditRepository {

    private final DataSource dataSource;

    public ToolAuditRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * 写一条审计。
     *
     * @param conversationId 会话 id，可为 {@code null}
     * @param toolName 工具名
     * @param arguments 参数 JSON
     * @param decision {@code allowed} / {@code rejected} / {@code pending}
     * @param result 执行结果，未执行时为 {@code null}
     */
    public void record(
            String conversationId,
            String toolName,
            String arguments,
            String decision,
            String result) {
        String sql =
                """
                INSERT INTO tool_audit (id, conversation_id, tool_name, arguments, decision, result, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            statement.setString(1, UUID.randomUUID().toString());
            statement.setString(2, conversationId);
            statement.setString(3, toolName);
            statement.setString(4, arguments);
            statement.setString(5, decision);
            statement.setString(6, result);
            statement.setString(7, Instant.now().toString());
            statement.executeUpdate();
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException("写入工具审计失败（" + e.getMessage() + "）", e);
        }
    }

    /** 读出最近的审计记录，按时间倒序。 */
    public List<ToolAuditEntry> recent(int limit) {
        String sql =
                """
                SELECT tool_name, arguments, decision, result, created_at FROM tool_audit
                ORDER BY created_at DESC LIMIT ?
                """;
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            try (var rows = statement.executeQuery()) {
                List<ToolAuditEntry> entries = new java.util.ArrayList<>();
                while (rows.next()) {
                    entries.add(
                            new ToolAuditEntry(
                                    rows.getString(1),
                                    rows.getString(2),
                                    rows.getString(3),
                                    rows.getString(4),
                                    rows.getString(5)));
                }
                return entries;
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException("读取工具审计失败（" + e.getMessage() + "）", e);
        }
    }

    /**
     * 一条审计记录。
     *
     * @param toolName 工具名
     * @param arguments 参数 JSON
     * @param decision 结论
     * @param result 结果
     * @param createdAt 时间
     */
    public record ToolAuditEntry(
            String toolName, String arguments, String decision, String result, String createdAt) {}
}
