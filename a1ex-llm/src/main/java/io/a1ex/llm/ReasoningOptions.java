package io.a1ex.llm;

import io.a1ex.common.error.ValidationException;
import io.a1ex.common.model.*;
import java.util.*;

import static io.a1ex.common.model.ReasoningEffort.*;

/** Controls for the OpenAI-compatible chat endpoint. A fixed thinking model has no selectable levels. */
record ReasoningOptions(boolean replay, Map<String, Object> parameters) {
    static List<ReasoningEffort> supported(ProviderType type, String id) {
        return switch (type) {
            case DEEPSEEK -> switch (id) {
                case "deepseek-flash", "deepseek-v4-flash", "deepseek-v4-pro" -> List.of(OFF, LOW, HIGH);
                default -> List.of();
            };
            case OPENAI -> switch (id) {
                case "o3-mini", "o3", "o4-mini", "gpt-5", "gpt-5-mini", "gpt-5-nano" -> List.of(LOW, MEDIUM, HIGH);
                case "gpt-5.1", "gpt-5.2", "gpt-5.4" -> List.of(OFF, LOW, MEDIUM, HIGH);
                default -> List.of();
            };
            case OLLAMA -> switch (id.split(":", 2)[0]) {
                case "gpt-oss" -> List.of(LOW, MEDIUM, HIGH);
                case "qwen3" -> id.matches("qwen3:(0.6b|1.7b|4b|8b|14b|30b|32b|235b|latest)")
                        ? List.of(OFF, HIGH) : List.of();
                default -> List.of();
            };
            case KIMI -> switch (id) {
                case "kimi-k2.5" -> List.of(OFF, HIGH);
                case "kimi-k3.1-pro", "kimi-k3.1-pro-highspeed" -> List.of(LOW, HIGH);
                default -> List.of();
            };
            case CUSTOM -> List.of();
        };
    }

    static ReasoningOptions forRequest(LlmClient.Request request) {
        var type = request.provider().providerType();
        var profile = request.profile();
        var effort = request.reasoningEffort();
        if (effort != null && !profile.supportedReasoningEfforts().contains(effort)) {
            throw new ValidationException("当前模型不支持所选思考强度");
        }
        boolean replay = profile.supportsReasoning() && effort != OFF
                && (type == ProviderType.DEEPSEEK || type == ProviderType.KIMI);
        if (effort == null) return new ReasoningOptions(replay, Map.of());
        var params = new HashMap<String, Object>();
        boolean kimiSwitch = type == ProviderType.KIMI && profile.modelId().equals("kimi-k2.5");
        if (type == ProviderType.DEEPSEEK || kimiSwitch) {
            params.put("thinking", Map.of("type", effort == OFF ? "disabled" : "enabled"));
        }
        if (!kimiSwitch && !(type == ProviderType.DEEPSEEK && effort == OFF)) {
            params.put("reasoning_effort", effort == OFF ? "none" : effort.name().toLowerCase(Locale.ROOT));
        }
        return new ReasoningOptions(replay, params);
    }
}
