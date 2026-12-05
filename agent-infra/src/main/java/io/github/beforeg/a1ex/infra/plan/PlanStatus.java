package io.github.beforeg.a1ex.infra.plan;

/** 计划状态，对应 {@code plan.status} 列。 */
public enum PlanStatus {
    /** 已生成、等用户确认。 */
    PENDING("pending"),
    /** 用户已确认，正在执行。 */
    RUNNING("running"),
    /** 所有步骤执行完毕。 */
    DONE("done"),
    /** 某一步失败，停止。 */
    FAILED("failed"),
    /** 用户取消。 */
    CANCELLED("cancelled"),
    /** 应用在执行中退出，等用户点「继续执行」。 */
    SUSPENDED("suspended");

    private final String code;

    PlanStatus(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static PlanStatus fromCode(String code) {
        for (PlanStatus status : values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        throw new IllegalArgumentException("未知的计划状态：" + code);
    }
}
