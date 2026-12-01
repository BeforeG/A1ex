package io.github.beforeg.a1ex.core.tool;

/** 工具执行失败（可预期），消息会作为工具结果回给模型。 */
public class ToolException extends RuntimeException {

    public ToolException(String message) {
        super(message);
    }

    public ToolException(String message, Throwable cause) {
        super(message, cause);
    }
}
