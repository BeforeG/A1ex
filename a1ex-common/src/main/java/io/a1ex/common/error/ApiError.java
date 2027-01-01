package io.a1ex.common.error;

import java.time.Instant;
import java.util.Map;

public record ApiError(ErrorCode code, String message, Map<String, Object> details, Instant timestamp) {
    public ApiError(ErrorCode code, String message) {
        this(code, message, Map.of(), Instant.now());
    }
}
