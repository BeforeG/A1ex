package io.a1ex.tools;

import io.a1ex.common.error.ValidationException;
import io.a1ex.common.model.ToolRiskLevel;
import io.a1ex.common.util.JsonCodec;
import java.util.*;
import java.util.function.Function;

public final class LifeTools {
    private LifeTools() {}

    private record Tool(String name, String description, String fields, Function<Map<String, Object>, Object> run)
            implements A1exTool {
        public String category() { return "life"; }
        public ToolRiskLevel riskLevel() { return ToolRiskLevel.MUTATING; }
        public Map<String, Object> parametersSchema() {
            var properties = new LinkedHashMap<String, Object>();
            for (String field : fields.split(" ")) {
                String type = switch (field) {
                    case "targetPrice", "price" -> "number";
                    case "done", "inStock" -> "boolean";
                    default -> "string";
                };
                properties.put(field, Map.of("type", type));
            }
            return Map.of("type", "object", "properties", properties);
        }

        public String execute(ToolContext context, Map<String, Object> args) {
            return JsonCodec.write(run.apply(args));
        }
    }

    private static String action(Map<String, Object> args) {
        return args.getOrDefault("action", "create").toString();
    }

    private static <T> T input(Map<String, Object> args, Class<T> type) {
        return JsonCodec.read(JsonCodec.write(args), type);
    }

    private static String id(Map<String, Object> args, String key) {
        if (args.get(key) instanceof String s && !s.isBlank()) return s;
        throw new ValidationException("Missing " + key);
    }

    public static void register(ToolRegistry registry, LifeSecretaryService life) {
        registry.register(new Tool("manage_alarm", "action: list or create. triggerAt is ISO-8601 with offset.",
                "action title triggerAt repeatRule note soundKey", args -> switch (action(args)) {
                    case "list" -> life.alarms();
                    case "create" -> life.alarm(null, input(args, LifeSecretaryService.AlarmInput.class));
                    default -> throw new ValidationException("Unknown alarm action");
                }));
        registry.register(new Tool("manage_plan", "action: list, create, add_item or toggle_item with planId and itemId.",
                "action planId itemId title category description targetDate done", args -> switch (action(args)) {
                    case "list" -> life.plans();
                    case "create" -> life.plan(null, input(args, LifeSecretaryService.PlanInput.class));
                    case "add_item" -> life.changeStep(id(args, "planId"), null, id(args, "title"), false);
                    case "toggle_item" -> life.changeStep(id(args, "planId"), id(args, "itemId"), null,
                            !Boolean.FALSE.equals(args.get("done")));
                    default -> throw new ValidationException("Unknown plan action");
                }));
        registry.register(new Tool("track_price", "action: list, create, snapshot. Compare prices against targetPrice.",
                "action productName category targetPrice currency notes watchId sourceName price url inStock",
                args -> switch (action(args)) {
                    case "list" -> life.prices();
                    case "create" -> life.track(input(args, LifeSecretaryService.WatchInput.class));
                    case "snapshot" -> {
                        String id = id(args, "watchId");
                        life.quote(id, input(args, LifeSecretaryService.Quote.class));
                        yield life.watch(id);
                    }
                    default -> throw new ValidationException("Unknown price action");
                }));
        registry.register(new Tool("draft_email", "Create a local draft only. The user must review and send manually.",
                "toAddress subject bodyMarkdown", a -> life.draft(input(a, LifeSecretaryService.DraftInput.class))));
    }
}
