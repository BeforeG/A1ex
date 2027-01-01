package io.a1ex.common.model;

import java.time.Instant;

public record EmailDraft(
        String id,
        String configId,
        String toAddress,
        String subject,
        String bodyMarkdown,
        ApprovalStatus approvalStatus,
        Instant createdAt,
        Instant sentAt) {
}
