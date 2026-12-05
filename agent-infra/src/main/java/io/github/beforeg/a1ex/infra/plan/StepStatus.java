package io.github.beforeg.a1ex.infra.plan;

/** 计划步骤状态，对应 {@code plan_step.status} 列。 */
public enum StepStatus {
    /** 还没执行。 */
    PENDING("pending"),
    /** 正在执行。 */
    RUNNING("running"),
    /** 执行成功。 */
    DONE("done"),
    /** 执行失败。 */
    FAILED("failed");

    private final String code;

    StepStatus(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static StepStatus fromCode(String code) {
        for (StepStatus status : values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        throw new IllegalArgumentException("未知的步骤状态：" + code);
    }
}
