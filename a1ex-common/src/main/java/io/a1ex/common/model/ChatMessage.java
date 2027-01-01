package io.a1ex.common.model;

import java.time.Instant;
import java.util.List;

public record ChatMessage(
        String id,
        String conversationId,
        MessageRole role,
        String content,
        String thinking,
        List<ToolCallRecord> toolCalls,
        List<RagCitation> citations,
        int promptTokens,
        int completionTokens,
        Instant createdAt) {
    public ChatMessage {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
        citations = citations == null ? List.of() : List.copyOf(citations);
    }
}
