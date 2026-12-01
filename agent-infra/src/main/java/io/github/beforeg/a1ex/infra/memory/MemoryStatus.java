package io.github.beforeg.a1ex.infra.memory;

/** 记忆状态：模型提取出来的先是待确认，用户确认后才生效。 */
public enum MemoryStatus {
    /** 待确认：不会注入任何提示。 */
    PENDING("pending"),
    /** 已确认：会进入画像。 */
    CONFIRMED("confirmed"),
    /** 已拒绝：保留记录但不再使用。 */
    REJECTED("rejected");

    private final String code;

    MemoryStatus(String code) {
        this.code = code;
    }

    /** 存进数据库的字符串。 */
    public String code() {
        return code;
    }

    /**
     * 从数据库字符串解析状态。
     *
     * @param code 数据库里的值
     * @return 对应的状态
     * @throws IllegalArgumentException 未知状态
     */
    public static MemoryStatus fromCode(String code) {
        for (MemoryStatus status : values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        throw new IllegalArgumentException("未知的记忆状态：" + code);
    }
}
