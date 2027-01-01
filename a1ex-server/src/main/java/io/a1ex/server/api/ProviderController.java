package io.a1ex.server.api;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.a1ex.common.error.ValidationException;
import io.a1ex.common.error.ResourceNotFoundException;
import io.a1ex.llm.ModelProfileRegistry;
import io.a1ex.llm.ProviderConnectionTester;
import io.a1ex.common.model.*;
import io.a1ex.common.util.SecretMasker;
import io.a1ex.storage.ProviderCredentials;
import io.a1ex.storage.repo.ProviderRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.*;

@RestController
@RequestMapping("/api/v1/providers")
public class ProviderController {
    private final ModelProfileRegistry registry;
    private final ProviderConnectionTester tester;
    private final ProviderRepository providers;
    private final ProviderCredentials credentials;

    public ProviderController(ProviderRepository providers, ProviderCredentials credentials,
                              ModelProfileRegistry registry, ProviderConnectionTester tester) {
        this.registry = registry;
        this.tester = tester;
        this.providers = providers;
        this.credentials = credentials;
    }

    public record Input(@NotBlank String displayName, @NotNull ProviderType providerType,
                        @NotNull AuthMode authMode, @NotBlank String baseUrl, String apiKey,
                        @NotBlank String defaultModel, Map<@NotBlank String, @NotNull String> extraHeaders,
                        @Positive Integer contextWindowOverride, Boolean enabled, Boolean isDefault) {
        @Override
        public String toString() {
            return "Provider input [redacted]";
        }
    }

    public record View(@JsonUnwrapped ProviderConfig config, String apiKeyMasked, boolean hasApiKey) {}

    @GetMapping
    Items<View> list() {
        return new Items<>(providers.list().stream().map(this::view).toList());
    }

    @GetMapping("/models")
    Items<ModelProfile> models() {
        return new Items<>(registry.catalog(providers.list()));
    }

    @PostMapping("/{id}/test")
    ProviderConnectionTester.Report test(@PathVariable String id) {
        return tester.test(providers.find(id).orElseThrow(() ->
                new ResourceNotFoundException("Provider not found")));
    }

    @PutMapping("/{id}")
    synchronized View save(@PathVariable String id, @Valid @RequestBody Input input) {
        if (!id.matches("[A-Za-z0-9_-]{1,80}")) throw new ValidationException("Invalid provider ID");
        validateUrl(input.baseUrl());
        var existing = providers.find(id);
        var current = credentials.get(id);
        boolean changedOrigin = existing.isPresent() &&
                !URI.create(existing.get().baseUrl()).resolve("/").equals(URI.create(input.baseUrl()).resolve("/"));
        String key = input.apiKey();
        if (key == null || key.equals(SecretMasker.mask(current.apiKey()))) key = changedOrigin ? "" : current.apiKey();
        if (key.isBlank()) key = "";
        var headers = new HashMap<>(input.extraHeaders() == null && !changedOrigin ? current.headers()
                : Objects.requireNonNullElse(input.extraHeaders(), Map.<String, String>of()));
        var masked = new HashMap<String, String>();
        for (var entry : headers.entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();
            if (!name.matches("[A-Za-z0-9_-]+") || value.contains("\r") || value.contains("\n")) {
                throw new ValidationException("Invalid provider header");
            }
            String prior = current.headers().get(name);
            if (prior != null && value.equals(SecretMasker.mask(prior))) {
                if (changedOrigin) throw new ValidationException("Re-enter custom headers for a new provider origin");
                entry.setValue(prior);
            }
            masked.put(name, SecretMasker.mask(entry.getValue()));
        }
        boolean enabled = input.enabled() == null ? existing.map(ProviderConfig::enabled).orElse(true) : input.enabled();
        boolean primary = input.isDefault() == null
                ? existing.map(ProviderConfig::isDefault).orElse(false) : input.isDefault();
        if (primary && !enabled) throw new ValidationException("Default provider must be enabled");
        var config = new ProviderConfig(id, input.displayName(), input.providerType(), input.authMode(),
                input.baseUrl(), input.defaultModel(), masked, input.contextWindowOverride(), enabled, primary);
        credentials.save(config, new ProviderCredentials.Secrets(key, headers));
        registry.discovered(id, List.of());
        return view(config);
    }

    private View view(ProviderConfig config) {
        String key = credentials.get(config.id()).apiKey();
        return new View(config, SecretMasker.mask(key), !key.isEmpty());
    }

    private static void validateUrl(String url) {
        try {
            URI uri = URI.create(url);
            if (uri.getHost() != null && ("https".equalsIgnoreCase(uri.getScheme())
                    || "http".equalsIgnoreCase(uri.getScheme())) && uri.getRawUserInfo() == null
                    && uri.getRawQuery() == null && uri.getRawFragment() == null) return;
        } catch (IllegalArgumentException ignored) {
            // Avoid reflecting URLs that might contain credentials.
        }
        throw new ValidationException("Expected HTTP(S) base URL without credentials, query or fragment");
    }
}
