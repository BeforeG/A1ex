package io.a1ex.common.model;

import java.time.Instant;

public record ToolApprovalRequest(
        String id,
        String runId,
        String conversationId,
        String callId,
        String toolName,
        String summary,
        String argumentsJson,
        ToolRiskLevel riskLevel,
        ApprovalStatus status,
        String note,
        Instant createdAt,
        Instant resolvedAt) {
}
