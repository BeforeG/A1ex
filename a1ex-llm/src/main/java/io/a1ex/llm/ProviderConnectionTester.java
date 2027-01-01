package io.a1ex.llm;

import com.fasterxml.jackson.databind.JsonNode;
import io.a1ex.common.model.*;
import io.a1ex.common.util.JsonCodec;
import io.a1ex.storage.ProviderCredentials;

import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

public final class ProviderConnectionTester {
    public record Report(boolean ok, long latencyMs, List<String> discoveredModels, String error) {}
    private final ProviderCredentials credentials;
    private final ModelProfileRegistry registry;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

    public ProviderConnectionTester(ProviderCredentials credentials, ModelProfileRegistry registry) {
        this.credentials = credentials;
        this.registry = registry;
    }

    static String base(ProviderConfig provider) {
        String url = provider.baseUrl().replaceFirst("/+$", "");
        return provider.providerType() == ProviderType.OLLAMA && !url.endsWith("/v1") ? url + "/v1" : url;
    }

    public Report test(ProviderConfig provider) {
        long start = System.nanoTime();
        try {
            var secrets = credentials.get(provider.id());
            boolean ollama = provider.providerType() == ProviderType.OLLAMA;
            if (!ollama && provider.authMode() == AuthMode.API_KEY && secrets.apiKey().isBlank()) {
                return new Report(false, elapsed(start), List.of(), "Missing API key");
            }
            String url = ollama ? base(provider).replaceFirst("/v1$", "") + "/api/tags" : base(provider) + "/models";
            var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8));
            if (!secrets.apiKey().isBlank()) request.header("Authorization", "Bearer " + secrets.apiKey());
            secrets.headers().forEach(request::setHeader);
            var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                return new Report(false, elapsed(start), List.of(), "HTTP " + response.statusCode());
            }
            var items = JsonCodec.read(response.body(), JsonNode.class).path(ollama ? "models" : "data");
            if (!items.isArray()) throw new IllegalArgumentException();
            var ids = new LinkedHashSet<String>();
            for (var item : items) {
                String name = item.path(ollama ? "name" : "id").asText("");
                if (name.isBlank() || name.length() > 256) continue;
                if (!secrets.apiKey().isEmpty() && name.contains(secrets.apiKey())) continue;
                if (secrets.headers().values().stream().noneMatch(v -> !v.isEmpty() && name.contains(v))) ids.add(name);
            }
            registry.discovered(provider.id(), List.copyOf(ids));
            return new Report(true, elapsed(start), List.copyOf(ids), null);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return new Report(false, elapsed(start), List.of(), "Provider connection failed");
        }
    }

    private static long elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}
