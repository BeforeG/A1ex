package io.github.beforeg.a1ex.core.tool;

import java.util.Map;

/**
 * 工具执行前的闸门：权限策略、用户确认都在这一层拦截。
 *
 * <p>M3-1 先用「全部放行」的实现跑通循环，M3-2 再换成按风险等级确认的策略。
 */
@FunctionalInterface
public interface ToolGate {

    /**
     * 判断是否允许执行。
     *
     * @param tool 工具
     * @param arguments 参数
     * @param conversationId 所属会话
     * @return 结论与原因
     */
    GateDecision check(A1exTool tool, Map<String, Object> arguments, String conversationId);

    /**
     * 闸门结论：直接放行、需要用户确认、拒绝。
     *
     * @param allowed 是否允许执行
     * @param needsConfirmation 是否需要用户确认（确认通过后才执行）
     * @param reason 拒绝原因，允许或需确认时为 {@code null}
     */
    record GateDecision(boolean allowed, boolean needsConfirmation, String reason) {

        public static GateDecision allow() {
            return new GateDecision(true, false, null);
        }

        public static GateDecision confirm() {
            return new GateDecision(true, true, null);
        }

        public static GateDecision deny(String reason) {
            return new GateDecision(false, false, reason);
        }
    }
}
