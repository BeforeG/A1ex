package io.a1ex.common.model;

import java.time.LocalDate;

public record Plan(
        String id,
        String title,
        String category,
        String description,
        LocalDate targetDate,
        int priority,
        int completionPercentage, java.time.Instant createdAt) {
    public Plan(String id, String title, String category, String description, LocalDate targetDate, int priority,
                int completionPercentage) {
        this(id, title, category, description, targetDate, priority, completionPercentage, java.time.Instant.now());
    }
}
