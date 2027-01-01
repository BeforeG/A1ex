package io.a1ex.common.model;

import java.time.Instant;

public record RagCollection(
        String id,
        String name,
        String description,
        String workspaceId,
        Instant createdAt) {
}
