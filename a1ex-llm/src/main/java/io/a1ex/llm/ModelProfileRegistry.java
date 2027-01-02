package io.a1ex.llm;

import io.a1ex.common.model.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class ModelProfileRegistry {
    private static final List<ModelProfile> CATALOG = List.of(
            new ModelProfile("deepseek", "deepseek-chat", 65536, 8192, false, true, .72),
            new ModelProfile("deepseek", "deepseek-reasoner", 65536, 8192, true, true, .72),
            new ModelProfile("deepseek", "deepseek-flash", 131072, 8192, true, true, .72),
            new ModelProfile("deepseek", "deepseek-v4-pro", 131072, 8192, true, true, .72),
            new ModelProfile("ollama", "qwen3:8b", 32768, 4096, true, true, .72),
            new ModelProfile("ollama", "deepseek-r1:8b", 32768, 4096, true, false, .72),
            new ModelProfile("ollama", "llama3.3", 32768, 4096, false, true, .72),
            new ModelProfile("kimi", "moonshot-v1-128k", 131072, 8192, false, true, .72),
            new ModelProfile("kimi", "kimi-k2-0905-preview", 131072, 8192, false, true, .72),
            new ModelProfile("openai", "gpt-4o", 131072, 16384, false, true, .72),
            new ModelProfile("openai", "gpt-4.1", 131072, 16384, false, true, .72),
            new ModelProfile("openai", "o3-mini", 131072, 16384, true, true, .72));

    private final Map<String, List<String>> discovered = new ConcurrentHashMap<>();

    public void discovered(String id, List<String> models) {
        discovered.put(id, List.copyOf(models));
    }

    public List<ModelProfile> catalog(List<ProviderConfig> providers) {
        var result = new ArrayList<ModelProfile>();
        for (var p : providers) {
            var ids = new LinkedHashSet<String>();
            CATALOG.stream().filter(m -> m.providerId().equalsIgnoreCase(p.providerType().name()))
                    .map(ModelProfile::modelId).forEach(ids::add);
            ids.add(p.defaultModel());
            ids.addAll(discovered.getOrDefault(p.id(), List.of()));
            ids.forEach(id -> result.add(resolve(p, id)));
        }
        return result;
    }

    public ModelProfile resolve(ProviderConfig p, String model) {
        String id = model == null || model.isBlank() ? p.defaultModel() : model;
        var base = CATALOG.stream().filter(m -> m.providerId().equalsIgnoreCase(p.providerType().name())
                && m.modelId().equals(id)).findFirst()
                .orElseGet(() -> new ModelProfile(p.id(), id, 32768, 4096, false, true, .72));
        int window = Objects.requireNonNullElse(p.contextWindowOverride(), base.contextWindow());
        var levels = ReasoningOptions.supported(p.providerType(), id);
        boolean reasoning = !levels.isEmpty() || base.supportsReasoning()
                || p.providerType() == ProviderType.KIMI && id.equals("kimi-k2-thinking");
        return new ModelProfile(p.id(), id, window, Math.min(base.maxOutputTokens(), window / 4),
                reasoning, base.supportsTools(), base.compactionRatio(), Math.min(16000, Math.max(128, window / 6)), levels);
    }
}
