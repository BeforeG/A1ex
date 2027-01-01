package io.a1ex.common.model;

import java.math.BigDecimal;

public record PriceWatch(
        String id,
        String productName,
        String category,
        BigDecimal targetPrice,
        String currency,
        String notes) {
}
