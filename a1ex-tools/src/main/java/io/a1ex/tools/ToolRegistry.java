package io.a1ex.tools;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.*;
import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.common.util.JsonCodec;
import io.a1ex.storage.repo.ToolSettingsRepository;
import io.a1ex.storage.repo.ToolSettingsRepository.Setting;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class ToolRegistry {
    public record View(String name, String description, String category, ToolRiskLevel riskLevel,
                       ApprovalPolicy approvalPolicy, Map<String, Object> parametersSchema, boolean enabled) {
        @com.fasterxml.jackson.annotation.JsonProperty
        public String source() {
            return switch (category) {
                case "cli", "mcp" -> category;
                default -> "builtin";
            };
        }
    }
    private final Map<String, A1exTool> tools = new ConcurrentHashMap<>();
    private final Map<String, Setting> settings = new ConcurrentHashMap<>();
    private final ToolSettingsRepository repository;

    public ToolRegistry(ToolSettingsRepository repository) {
        this.repository = repository;
        repository.list().forEach(s -> settings.put(s.name(), s));
    }

    public void register(A1exTool tool) {
        if (!tool.name().matches("[a-zA-Z0-9_-]{1,64}")) throw new ValidationException("Invalid tool name");
        if (tools.putIfAbsent(tool.name(), tool) != null) throw new A1exException(ErrorCode.CONFLICT, "Duplicate tool");
    }

    public void remove(String name) {
        tools.remove(name);
        settings.remove(name);
        repository.delete(name);
    }

    void detach(String name) {
        tools.remove(name);
    }

    public View configure(String name, Boolean enabled, ToolRiskLevel risk, ApprovalPolicy policy) {
        var old = view(name);
        var value = new Setting(name, enabled == null ? old.enabled() : enabled,
                risk == null ? old.riskLevel() : risk, policy == null ? old.approvalPolicy() : policy);
        var original = tools.get(name).riskLevel();
        if (original != ToolRiskLevel.READ_ONLY && value.riskLevel() == ToolRiskLevel.READ_ONLY
                || (original == ToolRiskLevel.COMMAND || original == ToolRiskLevel.EXTERNAL)
                && value.riskLevel() == ToolRiskLevel.MUTATING) {
            throw new ValidationException("Cannot downgrade a privileged tool");
        }
        repository.save(value);
        settings.put(name, value);
        return view(name);
    }

    public View view(String name) {
        var t = tools.get(name);
        if (t == null) throw new ResourceNotFoundException("Tool not found");
        var s = settings.getOrDefault(name, new Setting(name, true, null, null));
        return new View(name, t.description(), t.category(), Objects.requireNonNullElse(s.riskLevel(), t.riskLevel()),
                s.approvalPolicy(), t.parametersSchema(), s.enabled());
    }

    public A1exTool require(String name) {
        var tool = tools.get(name);
        if (!view(name).enabled()) throw new SecurityViolationException("Tool disabled");
        return tool;
    }

    public List<View> list() {
        return tools.keySet().stream().sorted().map(this::view).toList();
    }

    public List<ToolSpecification> specifications() {
        return list().stream().filter(View::enabled).map(t -> {
            var schema = JsonObjectSchema.builder();
            if (t.parametersSchema().get("properties") instanceof Map<?, ?> fields) {
                fields.forEach((key, spec) -> schema.addProperty(key.toString(), JsonRawSchema.from(JsonCodec.write(spec))));
            }
            if (t.parametersSchema().get("required") instanceof List<?> required) {
                schema.required(required.stream().map(Object::toString).toList());
            }
            return ToolSpecification.builder().name(t.name()).description(t.description()).parameters(schema.build()).build();
        }).toList();
    }
}
