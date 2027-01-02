package io.a1ex.common.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public record ModelProfile(
        String providerId,
        String modelId,
        int contextWindow,
        int maxOutputTokens,
        boolean supportsReasoning,
        boolean supportsTools,
        double compactionRatio,
        int maxToolResultChars,
        List<ReasoningEffort> supportedReasoningEfforts) {
    public ModelProfile {
        supportedReasoningEfforts = List.copyOf(supportedReasoningEfforts);
    }

    public ModelProfile(String providerId, String modelId, int contextWindow, int maxOutputTokens,
                        boolean supportsReasoning, boolean supportsTools, double compactionRatio) {
        this(providerId, modelId, contextWindow, maxOutputTokens, supportsReasoning, supportsTools,
                compactionRatio, Math.min(16000, Math.max(128, contextWindow / 6)), List.of());
    }

    @JsonProperty public String displayName() { return modelId; }

    @JsonProperty public boolean supportsVision() {
        return "gpt-4.1".equals(modelId) || "gpt-4o".equals(modelId);
    }

    public int softThreshold() {
        return (int) ((contextWindow - maxOutputTokens) * compactionRatio);
    }
}
