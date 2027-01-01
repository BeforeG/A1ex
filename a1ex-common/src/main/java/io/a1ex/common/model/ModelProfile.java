package io.a1ex.common.model;

public record ModelProfile(
        String providerId,
        String modelId,
        int contextWindow,
        int maxOutputTokens,
        boolean supportsReasoning,
        boolean supportsTools,
        double compactionRatio) {
}
