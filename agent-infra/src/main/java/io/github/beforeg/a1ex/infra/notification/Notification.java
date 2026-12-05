package io.github.beforeg.a1ex.infra.notification;

import java.time.Instant;

/**
 * 应用内通知。
 *
 * @param id 通知 id
 * @param kind 类型，例如 scheduled_write_suspended / scheduled_run
 * @param title 标题
 * @param body 正文
 * @param read 是否已读
 * @param createdAt 创建时间
 */
public record Notification(
        String id, String kind, String title, String body, boolean read, Instant createdAt) {}
