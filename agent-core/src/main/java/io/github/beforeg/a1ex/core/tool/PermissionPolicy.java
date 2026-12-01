package io.github.beforeg.a1ex.core.tool;

/** 按风险等级决定要不要确认：读操作直接放行，写与删除要用户确认。 */
public final class PermissionPolicy {

    private final boolean autoApproveWrites;

    public PermissionPolicy() {
        this(false);
    }

    public PermissionPolicy(boolean autoApproveWrites) {
        this.autoApproveWrites = autoApproveWrites;
    }

    /**
     * 给出闸门结论。
     *
     * @param tool 工具
     * @return 放行、需确认或拒绝
     */
    public ToolGate.GateDecision decide(A1exTool tool) {
        return switch (tool.risk()) {
            case READ -> ToolGate.GateDecision.allow();
            case WRITE, DELETE ->
                    autoApproveWrites
                            ? ToolGate.GateDecision.allow()
                            : ToolGate.GateDecision.confirm();
        };
    }
}
