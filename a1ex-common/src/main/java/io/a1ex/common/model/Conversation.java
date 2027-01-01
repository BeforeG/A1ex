package io.a1ex.common.model;

import java.time.Instant;
import java.util.List;

public record Conversation(
        String id,
        String title,
        String workspaceId,
        String providerId,
        String modelId,
        String personaId,
        List<String> ragCollectionIds,
        String summaryText,
        String summaryUpToMsgId,
        int estimatedTokens,
        int compactedCount,
        boolean archived,
        Instant createdAt,
        Instant updatedAt) {
    public Conversation {
        ragCollectionIds = ragCollectionIds == null ? List.of() : List.copyOf(ragCollectionIds);
    }
}
