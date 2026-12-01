package io.github.beforeg.a1ex.infra.memory;

import java.time.Instant;

/**
 * 一条长期记忆。
 *
 * @param id 记忆 id
 * @param kind 类型：偏好 / 事实 / 画像
 * @param content 记忆正文
 * @param status 状态：待确认 / 已确认 / 已拒绝
 * @param createdAt 创建时间
 * @param confirmedAt 确认时间；未确认时为 {@code null}
 */
public record MemoryEntry(
        String id,
        MemoryKind kind,
        String content,
        MemoryStatus status,
        Instant createdAt,
        Instant confirmedAt) {}
