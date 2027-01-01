package io.a1ex.common.model;

import java.time.Instant;

public record Briefing(
        String id,
        String taskId,
        String title,
        String category,
        String contentMarkdown,
        boolean unread,
        boolean pinned,
        Instant createdAt) {
}
