package io.github.beforeg.a1ex.core.chat;

/** 消息角色，与数据库 {@code message.role} 的取值一致。 */
public enum MessageRole {
    SYSTEM,
    USER,
    ASSISTANT,
    TOOL;

    /** 转成数据库里的小写形式。 */
    public String dbValue() {
        return name().toLowerCase();
    }

    /** 从数据库的小写形式解析。 */
    public static MessageRole fromDb(String value) {
        return MessageRole.valueOf(value.toUpperCase());
    }

    /** 是否是需要展示给用户的角色（工具结果不直接展示）。 */
    public boolean isUserVisible() {
        return this == MessageRole.USER || this == MessageRole.ASSISTANT;
    }
}
