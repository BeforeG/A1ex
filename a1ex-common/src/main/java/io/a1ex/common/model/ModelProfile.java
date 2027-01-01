package io.a1ex.common.model;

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

    public int softThreshold() {
        return (int) ((contextWindow - maxOutputTokens) * compactionRatio);
    }
}
