package io.github.beforeg.a1ex.infra.conversation;

import io.github.beforeg.a1ex.core.chat.Conversation;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** 会话表读写。 */
public final class ConversationRepository {

    private final DataSource dataSource;

    public ConversationRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** 新建会话，标题为空时用「新对话」。 */
    public Conversation create(String title) {
        String id = UUID.randomUUID().toString();
        String now = Instant.now().toString();
        String normalizedTitle = title == null || title.isBlank() ? "新对话" : title.strip();
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "INSERT INTO conversation (id, title, created_at, updated_at, archived)"
                                        + " VALUES (?, ?, ?, ?, 0)")) {
            statement.setString(1, id);
            statement.setString(2, normalizedTitle);
            statement.setString(3, now);
            statement.setString(4, now);
            statement.executeUpdate();
        } catch (java.sql.SQLException e) {
            throw new ConversationException("创建会话失败（" + e.getMessage() + "）", e);
        }
        return new Conversation(id, normalizedTitle, now, now);
    }

    /** 按最近更新时间倒序列出未归档的会话。 */
    public List<Conversation> list() {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT id, title, created_at, updated_at FROM conversation"
                                        + " WHERE archived = 0 ORDER BY updated_at DESC, rowid DESC")) {
            try (var rows = statement.executeQuery()) {
                List<Conversation> result = new java.util.ArrayList<>();
                while (rows.next()) {
                    result.add(
                            new Conversation(
                                    rows.getString(1),
                                    rows.getString(2),
                                    rows.getString(3),
                                    rows.getString(4)));
                }
                return result;
            }
        } catch (java.sql.SQLException e) {
            throw new ConversationException("列出会话失败（" + e.getMessage() + "）", e);
        }
    }

    /** 查一个会话。 */
    public Optional<Conversation> find(String id) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT id, title, created_at, updated_at FROM conversation WHERE id = ?")) {
            statement.setString(1, id);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                return Optional.of(
                        new Conversation(
                                rows.getString(1),
                                rows.getString(2),
                                rows.getString(3),
                                rows.getString(4)));
            }
        } catch (java.sql.SQLException e) {
            throw new ConversationException("读取会话失败（" + e.getMessage() + "）", e);
        }
    }

    /** 改标题，同时刷新更新时间。 */
    public Optional<Conversation> rename(String id, String title) {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("标题不能为空");
        }
        String now = Instant.now().toString();
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE conversation SET title = ?, updated_at = ? WHERE id = ?")) {
            statement.setString(1, title.strip());
            statement.setString(2, now);
            statement.setString(3, id);
            if (statement.executeUpdate() == 0) {
                return Optional.empty();
            }
        } catch (java.sql.SQLException e) {
            throw new ConversationException("修改会话标题失败（" + e.getMessage() + "）", e);
        }
        return find(id);
    }

    /** 刷新会话的更新时间（收到新消息时调用）。 */
    public void touch(String id) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE conversation SET updated_at = ? WHERE id = ?")) {
            statement.setString(1, Instant.now().toString());
            statement.setString(2, id);
            statement.executeUpdate();
        } catch (java.sql.SQLException e) {
            throw new ConversationException("更新会话时间失败（" + e.getMessage() + "）", e);
        }
    }

    /** 删除会话，消息由外键级联删除。 */
    public boolean delete(String id) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement("DELETE FROM conversation WHERE id = ?")) {
            statement.setString(1, id);
            return statement.executeUpdate() > 0;
        } catch (java.sql.SQLException e) {
            throw new ConversationException("删除会话失败（" + e.getMessage() + "）", e);
        }
    }
}
