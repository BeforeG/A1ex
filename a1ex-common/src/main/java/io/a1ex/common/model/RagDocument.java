package io.a1ex.common.model;

import java.time.Instant;

public record RagDocument(
        String id,
        String collectionId,
        String name,
        String sourcePath,
        String sha256,
        Instant createdAt) {
}
