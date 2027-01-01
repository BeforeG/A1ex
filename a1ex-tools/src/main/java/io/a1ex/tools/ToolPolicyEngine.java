package io.a1ex.tools;

import io.a1ex.common.model.*;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class ToolPolicyEngine {
    public enum Action { ALLOW, ASK, DENY }
    private record Grant(String conversation, String workspace, ToolRegistry.View tool, String arguments) {}
    private final Set<Grant> grants = ConcurrentHashMap.newKeySet();

    private Grant key(ToolContext c, ToolRegistry.View tool, String args) {
        return new Grant(c.conversationId(), c.workspace() == null ? "" : c.workspace().id(),
                tool, args);
    }

    public Action decide(ToolContext c, ToolRegistry.View tool, String args) {
        if (!tool.enabled() || tool.approvalPolicy() == ApprovalPolicy.DENY) return Action.DENY;
        var workspace = c.workspace() == null ? ApprovalPolicy.ASK_BEFORE_RUN : c.workspace().approvalPolicy();
        boolean local = tool.category().equals("workspace");
        if (tool.riskLevel() == ToolRiskLevel.READ_ONLY && tool.approvalPolicy() == null
                && !Set.of("cli", "mcp").contains(tool.category())) return Action.ALLOW;
        if (workspace == ApprovalPolicy.DENY) return Action.DENY;
        if (grants.contains(key(c, tool, args))) return Action.ALLOW;
        var policy = tool.approvalPolicy() == null ? workspace : tool.approvalPolicy();
        if (local && c.workspace() != null && policy == ApprovalPolicy.AUTO_APPROVE_WORKSPACE
                && tool.riskLevel() == ToolRiskLevel.MUTATING) return Action.ALLOW;
        return Action.ASK;
    }

    public void remember(ToolContext c, ToolRegistry.View tool, String args) {
        grants.add(key(c, tool, args));
    }

    public void forget(String conversationId) {
        grants.removeIf(g -> g.conversation().equals(conversationId));
    }
}
