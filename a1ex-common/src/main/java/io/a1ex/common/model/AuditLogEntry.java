package io.a1ex.common.model;

import java.time.Instant;

public record AuditLogEntry(
        String id,
        String action,
        String resource,
        String details,
        boolean success,
        Instant createdAt) {
}
