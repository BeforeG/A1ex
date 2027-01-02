package io.a1ex.common.event;

import io.a1ex.common.model.MemoryLayer;
import io.a1ex.common.model.ReasoningEffort;
import io.a1ex.common.model.RunApprovalPolicy;
import io.a1ex.common.model.RagCitation;
import io.a1ex.common.model.ToolRiskLevel;
import java.util.List;

/** The SSE event name travels separately from the JSON payload. */
public sealed interface AgentStreamEvent {
    String runId();

    default String eventName() {
        return switch (this) {
            case RunStarted ignored -> "run_started";
            case Thinking ignored -> "thinking";
            case Token ignored -> "token";
            case PlanUpdate ignored -> "plan_update";
            case ToolCallStart ignored -> "tool_call_start";
            case ApprovalRequired ignored -> "approval_required";
            case ToolCallResult ignored -> "tool_call_result";
            case RagCitations ignored -> "rag_citations";
            case MemoryExtracted ignored -> "memory_extracted";
            case ContextCompacted ignored -> "context_compacted";
            case Done ignored -> "done";
            case ErrorEvent ignored -> "error";
        };
    }

    record Step(int index, String title, String status) {}
    record Insight(MemoryLayer layer, String content) {}

    record RunStarted(String runId, String conversationId, String modelId, int estimatedInputTokens, int contextWindow,
                      RunApprovalPolicy approvalPolicy, ReasoningEffort reasoningEffort)
            implements AgentStreamEvent {}

    record Thinking(String runId, String delta)
            implements AgentStreamEvent {}

    record Token(String runId, String delta)
            implements AgentStreamEvent {}

    record PlanUpdate(String runId, List<Step> steps)
            implements AgentStreamEvent {}

    record ToolCallStart(String runId, String callId, String toolName, String argumentsJson, ToolRiskLevel riskLevel)
            implements AgentStreamEvent {}

    record ApprovalRequired(String runId, String approvalId, String callId, String toolName, String summary, String argumentsJson, ToolRiskLevel riskLevel)
            implements AgentStreamEvent {}

    record ToolCallResult(String runId, String callId, String toolName, boolean success, String outputPreview,
                          long durationMs, long approvalWaitMs)
            implements AgentStreamEvent {}

    record RagCitations(String runId, List<RagCitation> citations)
            implements AgentStreamEvent {}

    record MemoryExtracted(String runId, int count, List<Insight> items)
            implements AgentStreamEvent {}

    record ContextCompacted(String runId, int beforeTokens, int afterTokens, String summaryPreview)
            implements AgentStreamEvent {}

    record Done(String runId, String messageId, int promptTokens, int completionTokens, int totalTokens, long latencyMs)
            implements AgentStreamEvent {}

    enum Stage { CONTEXT, LLM, TOOL, APPROVAL, PERSIST }

    record ErrorEvent(String runId, String code, String message, Stage stage, Integer httpStatus, boolean retryable)
            implements AgentStreamEvent {}
}
