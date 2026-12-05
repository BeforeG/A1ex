package io.github.beforeg.a1ex.infra.schedule;

import java.time.Instant;

/**
 * 一条定时任务。
 *
 * @param id 任务 id
 * @param name 名称
 * @param prompt 到点发给模型的提示词
 * @param schedule 调度表达式：`ONCE:&lt;ISO 时间&gt;` 表示一次性，否则是 Spring 六段 cron
 * @param timezone 时区，例如 Asia/Shanghai
 * @param enabled 是否启用
 * @param nextRunAt 下次执行时间；已结束或停用时为 {@code null}
 * @param createdAt 创建时间
 */
public record ScheduledTask(
        String id,
        String name,
        String prompt,
        String schedule,
        String timezone,
        boolean enabled,
        Instant nextRunAt,
        Instant createdAt) {

    /** 是不是一次性任务。 */
    public boolean oneTime() {
        return schedule != null && schedule.startsWith("ONCE:");
    }
}
