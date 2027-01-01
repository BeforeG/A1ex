package io.a1ex.common.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public record UsageStat(
        String providerId,
        String modelId,
        LocalDate day,
        long promptTokens,
        long completionTokens,
        BigDecimal estimatedCost) {
    @com.fasterxml.jackson.annotation.JsonProperty
    public BigDecimal estimatedCostUsd() { return estimatedCost; }
}
