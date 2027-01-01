package io.a1ex.common.model;

import java.util.Map;

public record ProviderConfig(
        String id,
        String displayName,
        ProviderType providerType,
        AuthMode authMode,
        String baseUrl,
        String defaultModel,
        Map<String, String> extraHeaders,
        Integer contextWindowOverride,
        boolean enabled,
        boolean isDefault) {
    public ProviderConfig {
        extraHeaders = extraHeaders == null ? Map.of() : Map.copyOf(extraHeaders);
    }
}
