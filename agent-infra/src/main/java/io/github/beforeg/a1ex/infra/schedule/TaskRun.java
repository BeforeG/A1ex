package io.github.beforeg.a1ex.infra.schedule;

import java.time.Instant;

/**
 * 一次任务执行记录。
 *
 * @param id 记录 id
 * @param taskId 任务 id
 * @param startedAt 开始时间
 * @param finishedAt 结束时间；还在跑时为 {@code null}
 * @param status running / done / failed / suspended
 * @param summary 结果或失败原因（截断）
 */
public record TaskRun(
        String id,
        String taskId,
        Instant startedAt,
        Instant finishedAt,
        String status,
        String summary) {}
