package io.a1ex.common.model;

import java.math.BigDecimal;

public record PriceWatch(
        String id,
        String productName,
        String category,
        BigDecimal targetPrice,
        String currency,
        String notes, java.time.Instant createdAt) {
    public PriceWatch(String id, String productName, String category, BigDecimal targetPrice, String currency, String notes) {
        this(id, productName, category, targetPrice, currency, notes, java.time.Instant.now());
    }
}
