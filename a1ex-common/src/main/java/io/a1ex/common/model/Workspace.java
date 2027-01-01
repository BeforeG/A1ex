package io.a1ex.common.model;

import java.time.Instant;

public record Workspace(
        String id,
        String name,
        String rootPath,
        String description,
        ApprovalPolicy approvalPolicy,
        Instant lastOpenedAt) {
}
