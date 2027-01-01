package io.a1ex.common.model;

import java.time.Instant;
import java.util.List;

public record MemoryItem(
        String id,
        MemoryLayer layer,
        String content,
        int importance,
        double confidence,
        List<String> tags,
        boolean pinned,
        String sourceConversationId,
        @com.fasterxml.jackson.annotation.JsonIgnore float[] embedding,
        int accessCount,
        Instant lastAccessedAt,
        Instant createdAt) {
    public MemoryItem {
        if (lastAccessedAt == null) lastAccessedAt = createdAt;
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
