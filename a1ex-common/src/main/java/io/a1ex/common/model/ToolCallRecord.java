package io.a1ex.common.model;

public record ToolCallRecord(
        String callId,
        String toolName,
        String argumentsJson,
        ToolRiskLevel riskLevel,
        boolean success,
        String outputPreview,
        long durationMs,
        long approvalWaitMs) {
    public ToolCallRecord(String callId, String toolName, String argumentsJson, ToolRiskLevel riskLevel,
                          boolean success, String outputPreview, long durationMs) {
        this(callId, toolName, argumentsJson, riskLevel, success, outputPreview, durationMs, 0);
    }
}
