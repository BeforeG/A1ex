package io.github.beforeg.a1ex.infra.memory;

/** 记忆类型，对应 {@code memory.kind} 列的取值。 */
public enum MemoryKind {
    /** 用户偏好，例如「喜欢简洁的回答」。 */
    PREFERENCE("preference"),
    /** 用户事实，例如「在做 Java 项目」。 */
    FACT("fact"),
    /** 画像摘要（预留给后续版本）。 */
    PROFILE("profile");

    private final String code;

    MemoryKind(String code) {
        this.code = code;
    }

    /** 存进数据库的字符串。 */
    public String code() {
        return code;
    }

    /**
     * 从数据库字符串解析类型。
     *
     * @param code 数据库里的值
     * @return 对应的类型
     * @throws IllegalArgumentException 未知类型
     */
    public static MemoryKind fromCode(String code) {
        for (MemoryKind kind : values()) {
            if (kind.code.equals(code)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("未知的记忆类型：" + code);
    }
}
