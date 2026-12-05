package io.github.beforeg.a1ex.app.notification;

import io.github.beforeg.a1ex.infra.notification.Notification;
import io.github.beforeg.a1ex.infra.notification.NotificationRepository;
import java.util.List;
import org.springframework.stereotype.Service;

/** 应用内通知：定时任务等无人值守场景产生，界面上以铃铛展示。 */
@Service
public class NotificationService {

    /** 通知类型：定时任务里有写操作被挂起。 */
    public static final String KIND_SCHEDULED_WRITE_SUSPENDED = "scheduled_write_suspended";

    private final NotificationRepository notifications;

    public NotificationService(NotificationRepository notifications) {
        this.notifications = notifications;
    }

    /** 新建一条通知。 */
    public void notify(String kind, String title, String body) {
        notifications.create(kind, title, body);
    }

    /** 最近的通知。 */
    public List<Notification> list(int limit) {
        return notifications.list(limit);
    }

    /** 未读数。 */
    public int unreadCount() {
        return notifications.unreadCount();
    }

    /** 标记已读。 */
    public boolean markRead(String id) {
        return notifications.markRead(id);
    }

    /** 全部已读。 */
    public int markAllRead() {
        return notifications.markAllRead();
    }
}
