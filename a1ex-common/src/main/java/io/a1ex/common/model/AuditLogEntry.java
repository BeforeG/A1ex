package io.a1ex.common.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.a1ex.common.util.JsonCodec;
import java.time.Instant;
import java.util.Map;

public record AuditLogEntry(
        String id,
        String action,
        String resource,
        String details,
        boolean success,
        Instant createdAt) {
    @JsonProperty public String category() {
        int separator = action.indexOf('.');
        return separator > 0 ? action.substring(0, separator) : "tool";
    }

    @JsonProperty public String target() { return resource; }
    @JsonProperty public String outcome() { return success ? "SUCCESS" : "FAILURE"; }
    @JsonProperty public String detailJson() {
        return details == null ? null : JsonCodec.write(Map.of("message", details));
    }
}
