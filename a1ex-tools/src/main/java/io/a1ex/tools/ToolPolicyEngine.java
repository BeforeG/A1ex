package io.a1ex.tools;

import io.a1ex.common.model.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static io.a1ex.common.model.RunApprovalPolicy.*;
import static io.a1ex.common.model.ToolRiskLevel.MUTATING;

public final class ToolPolicyEngine {
    public enum Action { ALLOW, ASK, DENY }
    private record Grant(String conversation, String workspace, String tool, String action, String resource) {}
    private final Set<Grant> grants = ConcurrentHashMap.newKeySet();

    public static RunApprovalPolicy effective(Workspace workspace, RunApprovalPolicy override) {
        if (workspace != null && workspace.approvalPolicy() == ApprovalPolicy.DENY) return RunApprovalPolicy.READ_ONLY;
        if (override != null) return override;
        return workspace != null && workspace.approvalPolicy() == ApprovalPolicy.AUTO_APPROVE_WORKSPACE
                ? AUTO_APPROVE_WORKSPACE : ASK_BEFORE_RUN;
    }

    private static String operation(ToolRegistry.View tool, Map<String, Object> args) {
        return switch (tool.category()) {
            case "life", "scheduler" -> Objects.toString(args.get("action"), "create");
            default -> tool.name();
        };
    }

    private static boolean safeLocalWrite(ToolRegistry.View tool, String action) {
        if (tool.riskLevel() != MUTATING) return false;
        return switch (tool.category()) {
            case "workspace" -> Set.of("write_file", "patch_file").contains(tool.name());
            case "life" -> switch (tool.name()) {
                case "manage_alarm", "draft_email" -> action.equals("create");
                case "manage_plan" -> Set.of("create", "add_item", "toggle_item").contains(action);
                case "track_price" -> Set.of("create", "snapshot").contains(action);
                default -> false;
            };
            case "scheduler" -> tool.name().equals("manage_schedule")
                    && Set.of("create", "update", "toggle").contains(action);
            default -> false;
        };
    }

    public ToolRiskLevel risk(ToolRegistry.View tool, Map<String, Object> args) {
        if (tool.riskLevel() == MUTATING && operation(tool, args).equals("list")
                && (tool.category().equals("scheduler") && tool.name().equals("manage_schedule")
                || tool.category().equals("life") && Set.of("manage_alarm", "manage_plan", "track_price").contains(tool.name()))) {
            return ToolRiskLevel.READ_ONLY;
        }
        return tool.riskLevel();
    }

    private Grant grant(ToolContext c, ToolRegistry.View tool, Map<String, Object> args) {
        String action = operation(tool, args);
        if (!safeLocalWrite(tool, action)) return null;
        String scope = switch (tool.category()) {
            case "workspace" -> args.get("path") instanceof String path && c.workspace() != null
                    ? WorkspacePathGuard.resolve(c.root(), path).toString() : null;
            case "scheduler" -> Objects.toString(args.get("taskId"), Objects.toString(args.get("workspaceId"), ""));
            default -> switch (tool.name()) {
                case "manage_plan" -> Objects.toString(args.get("planId"), "");
                case "track_price" -> Objects.toString(args.get("watchId"), "");
                case "draft_email" -> Objects.toString(args.get("toAddress"), "");
                default -> "";
            };
        };
        return scope == null ? null : new Grant(c.conversationId(), c.workspace() == null ? "" : c.workspace().id(),
                tool.name(), action, scope);
    }

    public Action decide(ToolContext c, ToolRegistry.View tool, Map<String, Object> args) {
        if (!tool.enabled() || tool.approvalPolicy() == ApprovalPolicy.DENY) return Action.DENY;
        var mode = effective(c.workspace(), c.approvalPolicy());
        boolean read = risk(tool, args) == ToolRiskLevel.READ_ONLY
                && !Set.of("cli", "mcp", "web").contains(tool.category());
        if (mode == RunApprovalPolicy.READ_ONLY && !read) return Action.DENY;
        if (tool.approvalPolicy() == ApprovalPolicy.ASK_BEFORE_RUN) return Action.ASK;
        if (read) return Action.ALLOW;
        Grant key = grant(c, tool, args);
        if (key == null) return Action.ASK;
        if (grants.contains(key)) return Action.ALLOW;
        if (tool.category().equals("workspace") && (mode == AUTO_APPROVE_WORKSPACE
                || tool.approvalPolicy() == ApprovalPolicy.AUTO_APPROVE_WORKSPACE)) return Action.ALLOW;
        return mode == FULL_AUTO ? Action.ALLOW : Action.ASK;
    }

    public void remember(ToolContext c, ToolRegistry.View tool, Map<String, Object> args) {
        Grant key = grant(c, tool, args);
        if (key != null) grants.add(key);
    }

    public void forget(String conversationId) {
        grants.removeIf(g -> g.conversation().equals(conversationId));
    }
}
