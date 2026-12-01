package io.github.beforeg.a1ex.infra.conversation;

import io.github.beforeg.a1ex.core.chat.ChatMessage;
import io.github.beforeg.a1ex.core.chat.MessageRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** 消息表读写。 */
public final class MessageRepository {

    private final DataSource dataSource;

    public MessageRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * 追加一条消息，顺序号自动取当前最大值 +1。
     *
     * @param conversationId 会话 id
     * @param role 角色
     * @param content 正文
     * @param thinking 思考内容，可为 {@code null}
     * @param toolCalls 工具调用 JSON，可为 {@code null}
     * @param status {@code complete} / {@code partial} / {@code error}
     * @return 落库后的消息
     */
    public ChatMessage append(
            String conversationId,
            MessageRole role,
            String content,
            String thinking,
            String toolCalls,
            String status) {
        int seq = nextSeq(conversationId);
        ChatMessage message =
                new ChatMessage(
                        UUID.randomUUID().toString(),
                        conversationId,
                        seq,
                        role,
                        content == null ? "" : content,
                        thinking,
                        toolCalls,
                        status,
                        Instant.now().toString());
        String sql =
                """
                INSERT INTO message
                    (id, conversation_id, seq, role, content, thinking, tool_calls, tool_call_id, status, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, NULL, ?, ?)
                """;
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            statement.setString(1, message.id());
            statement.setString(2, conversationId);
            statement.setInt(3, seq);
            statement.setString(4, role.dbValue());
            statement.setString(5, message.content());
            statement.setString(6, thinking);
            statement.setString(7, toolCalls);
            statement.setString(8, status);
            statement.setString(9, message.createdAt());
            statement.executeUpdate();
        } catch (java.sql.SQLException e) {
            throw new ConversationException("保存消息失败（" + e.getMessage() + "）", e);
        }
        return message;
    }

    /** 更新一条消息（流式结束后把最终内容写回去）。 */
    public void updateContent(String messageId, String content, String thinking, String status) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE message SET content = ?, thinking = ?, status = ? WHERE id = ?")) {
            statement.setString(1, content);
            statement.setString(2, thinking);
            statement.setString(3, status);
            statement.setString(4, messageId);
            statement.executeUpdate();
        } catch (java.sql.SQLException e) {
            throw new ConversationException("更新消息失败（" + e.getMessage() + "）", e);
        }
    }

    /** 按顺序列出会话里的全部消息。 */
    public List<ChatMessage> listByConversation(String conversationId) {
        String sql =
                """
                SELECT id, conversation_id, seq, role, content, thinking, tool_calls, status, created_at
                FROM message WHERE conversation_id = ? ORDER BY seq
                """;
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            statement.setString(1, conversationId);
            try (var rows = statement.executeQuery()) {
                List<ChatMessage> messages = new ArrayList<>();
                while (rows.next()) {
                    messages.add(map(rows));
                }
                return messages;
            }
        } catch (java.sql.SQLException e) {
            throw new ConversationException("读取消息失败（" + e.getMessage() + "）", e);
        }
    }

    /** 最近 N 条消息（按时间正序返回），用于上下文预算。 */
    public List<ChatMessage> listRecent(String conversationId, int limit) {
        List<ChatMessage> all = listByConversation(conversationId);
        return all.size() <= limit ? all : all.subList(all.size() - limit, all.size());
    }

    /** 单个消息。 */
    public Optional<ChatMessage> find(String messageId) {
        String sql =
                """
                SELECT id, conversation_id, seq, role, content, thinking, tool_calls, status, created_at
                FROM message WHERE id = ?
                """;
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            statement.setString(1, messageId);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(map(rows)) : Optional.empty();
            }
        } catch (java.sql.SQLException e) {
            throw new ConversationException("读取消息失败（" + e.getMessage() + "）", e);
        }
    }

    private int nextSeq(String conversationId) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT COALESCE(MAX(seq), 0) FROM message WHERE conversation_id = ?")) {
            statement.setString(1, conversationId);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? rows.getInt(1) + 1 : 1;
            }
        } catch (java.sql.SQLException e) {
            throw new ConversationException("读取消息序号失败（" + e.getMessage() + "）", e);
        }
    }

    private static ChatMessage map(java.sql.ResultSet rows) throws java.sql.SQLException {
        return new ChatMessage(
                rows.getString(1),
                rows.getString(2),
                rows.getInt(3),
                MessageRole.fromDb(rows.getString(4)),
                rows.getString(5),
                rows.getString(6),
                rows.getString(7),
                rows.getString(8),
                rows.getString(9));
    }
}
