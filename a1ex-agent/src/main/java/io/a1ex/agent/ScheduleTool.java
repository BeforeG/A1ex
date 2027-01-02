package io.a1ex.agent;

import io.a1ex.common.error.ValidationException;
import io.a1ex.common.model.*;
import io.a1ex.common.util.JsonCodec;
import io.a1ex.tools.A1exTool;
import io.a1ex.tools.ToolContext;
import java.time.Instant;
import java.util.*;

public final class ScheduleTool implements A1exTool {
    private final ProactiveSchedulerService scheduler;

    public ScheduleTool(ProactiveSchedulerService scheduler) {
        this.scheduler = scheduler;
    }

    @Override public String name() { return "manage_schedule"; }
    @Override public String category() { return "scheduler"; }
    @Override public ToolRiskLevel riskLevel() { return ToolRiskLevel.MUTATING; }
    @Override public String description() {
        return """
                Manage scheduled AI briefings. Use manage_alarm for a simple reminder.
                create needs name, prompt and CRON cronExpression (5 fields or 6 with seconds, day-of-month
                AND weekday if both restricted) or ONCE runAt (ISO-8601 with offset).
                update/toggle/delete/run_now require taskId. toggle requires enabled. Local zone: """
                + " " + scheduler.zoneId();
    }

    @Override public Map<String, Object> parametersSchema() {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("action", Map.of("type", "string", "enum",
                List.of("list", "create", "update", "toggle", "delete", "run_now")));
        fields.put("scheduleType", Map.of("type", "string", "enum", List.of("CRON", "ONCE")));
        for (var field : List.of("taskId", "name", "description", "cronExpression", "runAt", "prompt",
                "providerId", "modelId", "workspaceId")) fields.put(field, Map.of("type", "string"));
        for (var field : List.of("deliverBriefing", "enabled")) fields.put(field, Map.of("type", "boolean"));
        return Map.of("type", "object", "properties", fields, "required", List.of("action"));
    }

    private record Result(String taskId, Instant nextRunAt, String zoneId, ScheduledTask task, Briefing briefing) {}

    private static ProactiveSchedulerService.Input input(Map<String, Object> args) {
        var fields = new HashMap<>(args);
        if (!fields.containsKey("scheduleType")) {
            if (fields.containsKey("cronExpression")) fields.put("scheduleType", "CRON");
            else if (fields.containsKey("runAt")) fields.put("scheduleType", "ONCE");
        }
        try {
            return JsonCodec.read(JsonCodec.write(fields), ProactiveSchedulerService.Input.class);
        } catch (IllegalArgumentException error) {
            throw new ValidationException("Invalid schedule fields or ISO-8601 runAt");
        }
    }

    @Override public String execute(ToolContext context, Map<String, Object> args) {
        if (!(args.get("action") instanceof String action)) throw new ValidationException("Missing action");
        if (action.equals("list")) {
            return JsonCodec.write(Map.of("items", scheduler.list(), "zoneId", scheduler.zoneId()));
        }
        String id = args.get("taskId") instanceof String key ? key : "";
        if (!action.equals("create") && id.isBlank()) throw new ValidationException("Missing taskId");
        Briefing briefing = null;
        ScheduledTask task;
        switch (action) {
            case "create" -> task = scheduler.save(null, input(args));
            case "update" -> task = scheduler.save(id, input(args));
            case "toggle" -> {
                if (!(args.get("enabled") instanceof Boolean enabled)) throw new ValidationException("Missing enabled");
                task = scheduler.save(id, input(Map.of("enabled", enabled)));
            }
            case "delete" -> {
                scheduler.delete(id);
                return JsonCodec.write(new Result(id, null, scheduler.zoneId(), null, null));
            }
            case "run_now" -> {
                briefing = scheduler.runNow(id);
                task = scheduler.find(id);
            }
            default -> throw new ValidationException("Unknown schedule action");
        }
        return JsonCodec.write(new Result(task.id(), task.nextRunAt(), scheduler.zoneId(), task, briefing));
    }
}
