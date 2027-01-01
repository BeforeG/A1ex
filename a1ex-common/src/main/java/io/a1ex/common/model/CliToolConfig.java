package io.a1ex.common.model;

public record CliToolConfig(
        String id,
        String name,
        String description,
        String commandTemplate,
        ToolRiskLevel riskLevel,
        int timeoutSeconds,
        boolean enabled) {
}
