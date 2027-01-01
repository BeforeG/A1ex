package io.a1ex.common.model;

import java.time.Instant;

public record Alarm(
        String id,
        String title,
        Instant triggerAt,
        String repeatRule,
        String note,
        String soundKey,
        String status) {
}
