package io.github.beforeg.a1ex.infra.image;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** {@code message_image} 表的读写。 */
public final class MessageImageRepository {

    private final DataSource dataSource;

    public MessageImageRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** 保存一条图片元数据。 */
    public void save(
            String messageId, int ordinal, String mimeType, String fileName, long sizeBytes) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "INSERT INTO message_image (id, message_id, ordinal, mime_type,"
                                        + " file_name, size_bytes, created_at)"
                                        + " VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, UUID.randomUUID().toString());
            statement.setString(2, messageId);
            statement.setInt(3, ordinal);
            statement.setString(4, mimeType);
            statement.setString(5, fileName);
            statement.setLong(6, sizeBytes);
            statement.setString(7, Instant.now().toString());
            statement.executeUpdate();
        } catch (Exception e) {
            throw new ImageException("保存图片记录失败：" + e.getMessage(), e);
        }
    }

    /** 按 id 查图片。 */
    public Optional<MessageImage> find(String id) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement("SELECT * FROM message_image WHERE id = ?")) {
            statement.setString(1, id);
            try (var result = statement.executeQuery()) {
                return result.next() ? Optional.of(map(result)) : Optional.empty();
            }
        } catch (Exception e) {
            throw new ImageException("读取图片失败：" + e.getMessage(), e);
        }
    }

    /** 某个会话的全部消息图片，按消息分组（key 是 messageId）。 */
    public Map<String, List<MessageImage>> listByConversation(String conversationId) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT i.* FROM message_image i"
                                        + " JOIN message m ON m.id = i.message_id"
                                        + " WHERE m.conversation_id = ?"
                                        + " ORDER BY i.message_id, i.ordinal")) {
            statement.setString(1, conversationId);
            try (var result = statement.executeQuery()) {
                Map<String, List<MessageImage>> images = new LinkedHashMap<>();
                while (result.next()) {
                    MessageImage image = map(result);
                    images.computeIfAbsent(image.messageId(), key -> new ArrayList<>()).add(image);
                }
                return images;
            }
        } catch (Exception e) {
            throw new ImageException("读取会话图片失败：" + e.getMessage(), e);
        }
    }

    private static MessageImage map(java.sql.ResultSet result) throws java.sql.SQLException {
        return new MessageImage(
                result.getString("id"),
                result.getString("message_id"),
                result.getInt("ordinal"),
                result.getString("mime_type"),
                result.getString("file_name"),
                result.getLong("size_bytes"),
                Instant.parse(result.getString("created_at")));
    }
}
