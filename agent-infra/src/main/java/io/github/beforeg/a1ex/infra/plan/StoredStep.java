package io.github.beforeg.a1ex.infra.plan;

import java.time.Instant;

/**
 * 计划里的一步。
 *
 * @param id 步骤 id
 * @param ordinal 序号（从 1 开始）
 * @param title 步骤标题
 * @param status 执行状态
 * @param result 执行结果摘要；未执行时为 {@code null}
 * @param startedAt 开始时间
 * @param finishedAt 结束时间
 */
public record StoredStep(
        String id,
        int ordinal,
        String title,
        StepStatus status,
        String result,
        Instant startedAt,
        Instant finishedAt) {}
