package io.github.beforeg.a1ex.core;

/**
 * Agent 循环推给前端的 SSE 事件类型。
 *
 * <p>线名（wire name）是前后端约定的固定字符串，不能随意改动。
 */
public enum AgentEventType {
    TOKEN("token"),
    THINKING("thinking"),
    TOOL_REQUEST("tool_request"),
    APPROVAL_REQUIRED("approval_required"),
    TOOL_RESULT("tool_result"),
    ERROR("error"),
    DONE("done");

    private final String wireName;

    AgentEventType(String wireName) {
        this.wireName = wireName;
    }

    /** 返回推送给前端的事件名。 */
    public String wireName() {
        return wireName;
    }

    /**
     * 按线名解析事件类型。
     *
     * @param wireName 前端/协议中的事件名
     * @return 对应的事件类型
     * @throws IllegalArgumentException 线名为 {@code null} 或未知
     */
    public static AgentEventType fromWire(String wireName) {
        for (AgentEventType type : values()) {
            if (type.wireName.equals(wireName)) {
                return type;
            }
        }
        throw new IllegalArgumentException("未知的 SSE 事件类型: " + wireName);
    }
}
