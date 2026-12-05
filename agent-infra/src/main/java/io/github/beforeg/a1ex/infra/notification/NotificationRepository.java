package io.github.beforeg.a1ex.infra.notification;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;

/** {@code notification} 表的读写。 */
public final class NotificationRepository {

    private final DataSource dataSource;

    public NotificationRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * 新建通知。
     *
     * @return 通知 id
     */
    public String create(String kind, String title, String body) {
        String id = UUID.randomUUID().toString();
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "INSERT INTO notification (id, kind, title, body, read, created_at)"
                                        + " VALUES (?, ?, ?, ?, 0, ?)")) {
            statement.setString(1, id);
            statement.setString(2, kind);
            statement.setString(3, title);
            statement.setString(4, body);
            statement.setString(5, Instant.now().toString());
            statement.executeUpdate();
            return id;
        } catch (Exception e) {
            throw new NotificationException("创建通知失败：" + e.getMessage(), e);
        }
    }

    /** 最近的通知，新的在前。 */
    public List<Notification> list(int limit) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT id, kind, title, body, read, created_at FROM notification"
                                        + " ORDER BY created_at DESC LIMIT ?")) {
            statement.setInt(1, limit);
            try (var result = statement.executeQuery()) {
                List<Notification> notifications = new ArrayList<>();
                while (result.next()) {
                    notifications.add(map(result));
                }
                return List.copyOf(notifications);
            }
        } catch (Exception e) {
            throw new NotificationException("读取通知失败：" + e.getMessage(), e);
        }
    }

    /** 未读通知数。 */
    public int unreadCount() {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT COUNT(*) FROM notification WHERE read = 0");
                var result = statement.executeQuery()) {
            result.next();
            return result.getInt(1);
        } catch (Exception e) {
            throw new NotificationException("统计通知失败：" + e.getMessage(), e);
        }
    }

    /** 标记一条已读。 */
    public boolean markRead(String id) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE notification SET read = 1 WHERE id = ? AND read = 0")) {
            statement.setString(1, id);
            return statement.executeUpdate() > 0;
        } catch (Exception e) {
            throw new NotificationException("更新通知失败：" + e.getMessage(), e);
        }
    }

    /** 全部标记已读。 */
    public int markAllRead() {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE notification SET read = 1 WHERE read = 0")) {
            return statement.executeUpdate();
        } catch (Exception e) {
            throw new NotificationException("更新通知失败：" + e.getMessage(), e);
        }
    }

    private static Notification map(java.sql.ResultSet result) throws java.sql.SQLException {
        return new Notification(
                result.getString("id"),
                result.getString("kind"),
                result.getString("title"),
                result.getString("body"),
                result.getInt("read") == 1,
                Instant.parse(result.getString("created_at")));
    }
}
