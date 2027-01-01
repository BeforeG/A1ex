package io.a1ex.common.model;

import java.time.LocalDate;

public record PlanItem(
        String id,
        String planId,
        String parentId,
        String title,
        LocalDate dueDate,
        int priority,
        boolean completed) {
}
