package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.notification.NotificationService;
import io.github.beforeg.a1ex.infra.notification.Notification;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 应用内通知接口。 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private static final int LIMIT = 50;

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    /** 最近的通知与未读数。 */
    @GetMapping
    public ListView list() {
        return new ListView(notifications.unreadCount(), notifications.list(LIMIT));
    }

    /** 标记一条已读。 */
    @PostMapping("/{id}/read")
    public Map<String, Boolean> markRead(@PathVariable String id) {
        return Map.of("updated", notifications.markRead(id));
    }

    /** 全部标记已读。 */
    @PostMapping("/read-all")
    public Map<String, Integer> markAllRead() {
        return Map.of("updated", notifications.markAllRead());
    }

    /**
     * 通知列表。
     *
     * @param unread 未读数
     * @param notifications 通知
     */
    public record ListView(int unread, List<Notification> notifications) {}
}
