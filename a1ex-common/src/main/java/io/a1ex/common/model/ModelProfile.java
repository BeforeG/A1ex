package io.a1ex.common.model;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ModelProfile(
        String providerId,
        String modelId,
        int contextWindow,
        int maxOutputTokens,
        boolean supportsReasoning,
        boolean supportsTools,
        double compactionRatio,
        int maxToolResultChars) {
    public ModelProfile(String providerId, String modelId, int contextWindow, int maxOutputTokens,
                        boolean supportsReasoning, boolean supportsTools, double compactionRatio) {
        this(providerId, modelId, contextWindow, maxOutputTokens, supportsReasoning, supportsTools,
                compactionRatio, Math.min(16000, Math.max(128, contextWindow / 6)));
    }

    @JsonProperty public String displayName() { return modelId; }

    @JsonProperty public boolean supportsVision() {
        return "gpt-4.1".equals(modelId) || "gpt-4o".equals(modelId);
    }

    public int softThreshold() {
        return (int) ((contextWindow - maxOutputTokens) * compactionRatio);
    }
}
