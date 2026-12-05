package io.github.beforeg.a1ex.infra.plan;

import java.time.Instant;
import java.util.List;

/**
 * 持久化的一份计划及其步骤。
 *
 * @param id 计划 id
 * @param conversationId 所属会话
 * @param goal 目标
 * @param status 计划状态
 * @param createdAt 创建时间
 * @param updatedAt 更新时间
 * @param steps 按序号排列的步骤
 */
public record StoredPlan(
        String id,
        String conversationId,
        String goal,
        PlanStatus status,
        Instant createdAt,
        Instant updatedAt,
        List<StoredStep> steps) {

    /** 是否还有没执行完的步骤（用于「继续执行」）。 */
    public boolean hasPendingSteps() {
        return steps.stream().anyMatch(step -> step.status() == StepStatus.PENDING);
    }
}
