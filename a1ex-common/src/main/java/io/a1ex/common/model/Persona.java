package io.a1ex.common.model;

public record Persona(
        String id,
        String name,
        String tagline,
        String avatarKey,
        String soulMarkdown,
        String agentMarkdown,
        double temperature,
        boolean builtIn,
        boolean isDefault) {
}
