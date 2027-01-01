package io.a1ex.common.model;

import java.math.BigDecimal;
import java.time.Instant;

public record PriceSnapshot(
        String id,
        String watchId,
        String sourceName,
        BigDecimal price,
        String url,
        boolean inStock,
        Instant capturedAt) {
}
