package io.github.beforeg.a1ex.app.schedule;

import dev.langchain4j.model.chat.ChatModel;
import io.github.beforeg.a1ex.app.chat.ModelSettingsResolver;
import io.github.beforeg.a1ex.core.model.ModelSettings;
import io.github.beforeg.a1ex.infra.schedule.ScheduledTask;
import io.github.beforeg.a1ex.infra.schedule.ScheduledTaskRepository;
import io.github.beforeg.a1ex.infra.schedule.TaskRun;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

/**
 * 定时任务的调度与执行。
 *
 * <p>每 30 秒扫一次「到期」的任务；重启后第一次扫描会把停机期间到期的任务补执行一次（之后按调度重新计算）， 不会重复补跑。 执行结果写进 {@code task_run}；写操作的工具留给
 * M7-2 的无人值守策略处理，这里只跑模型的文本回答。
 */
@Service
public class ScheduledTaskService {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskService.class);

    /** 默认时区。 */
    public static final String DEFAULT_TIMEZONE = "Asia/Shanghai";

    private final ScheduledTaskRepository tasks;
    private final ModelSettingsResolver resolver;
    private final AtomicBoolean executing = new AtomicBoolean(false);

    public ScheduledTaskService(ScheduledTaskRepository tasks, ModelSettingsResolver resolver) {
        this.tasks = tasks;
        this.resolver = resolver;
    }

    /** 定时扫描入口。 */
    @Scheduled(fixedDelayString = "${a1ex.schedule.poll-millis:30000}", initialDelay = 30000)
    public void poll() {
        runDue();
    }

    /**
     * 执行所有到期任务。
     *
     * @return 本次执行的任务数
     */
    public int runDue() {
        if (!executing.compareAndSet(false, true)) {
            return 0;
        }
        try {
            List<ScheduledTask> due = tasks.due(Instant.now());
            for (ScheduledTask task : due) {
                execute(task);
            }
            return due.size();
        } finally {
            executing.set(false);
        }
    }

    /**
     * 立即执行一个任务（手动触发），不改它的调度。
     *
     * @param taskId 任务 id
     * @return 本次执行记录
     */
    public TaskRun runNow(String taskId) {
        ScheduledTask task =
                tasks.find(taskId)
                        .orElseThrow(() -> new IllegalArgumentException("任务不存在：" + taskId));
        execute(task);
        return tasks.listRuns(taskId, 1).get(0);
    }

    /** 执行一个任务并写执行记录，然后计算下次时间。 */
    private void execute(ScheduledTask task) {
        String runId = tasks.startRun(task.id());
        String status = "done";
        String summary;
        try {
            ModelSettings settings = resolver.settings();
            ChatModel model = resolver.provider().chatModel(settings);
            String answer = model.chat(task.prompt());
            summary = answer == null || answer.isBlank() ? "（模型没有返回内容）" : answer.strip();
        } catch (RuntimeException e) {
            status = "failed";
            summary = "执行失败：" + e.getMessage();
            log.warn("定时任务 {} 执行失败：{}", task.name(), e.getMessage());
        }
        tasks.finishRun(runId, status, summary);

        boolean enabled = !task.oneTime();
        Instant next = enabled ? nextRun(task.schedule(), task.timezone(), Instant.now()) : null;
        if (next == null) {
            enabled = false;
        }
        tasks.updateNextRun(task.id(), next, enabled);
    }

    /**
     * 解析调度表达式：`ONCE:&lt;ISO 时间&gt;` 是一次性任务，否则是 Spring 六段 cron。
     *
     * @param schedule 调度表达式
     * @param timezone 时区（为空用默认的 Asia/Shanghai）
     * @param now 计算下一次的基准时间
     * @return 规范化后的表达式与下一次执行时间
     */
    public static ParsedSchedule parse(String schedule, String timezone, Instant now) {
        if (schedule == null || schedule.isBlank()) {
            throw new IllegalArgumentException("调度表达式不能为空");
        }
        String trimmed = schedule.trim();
        if (trimmed.toUpperCase(Locale.ROOT).startsWith("ONCE:")) {
            try {
                Instant instant = Instant.parse(trimmed.substring(5).trim());
                return new ParsedSchedule(trimmed, instant);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("一次性任务的时间格式不对，应为 ONCE:2026-12-01T09:00:00Z");
            }
        }
        try {
            CronExpression expression = CronExpression.parse(trimmed);
            ZoneId zone =
                    ZoneId.of(timezone == null || timezone.isBlank() ? DEFAULT_TIMEZONE : timezone);
            java.time.ZonedDateTime next =
                    expression.next(java.time.ZonedDateTime.ofInstant(now, zone));
            if (next == null) {
                throw new IllegalArgumentException("调度表达式没有下次执行时间");
            }
            return new ParsedSchedule(trimmed, next.toInstant());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("无法解析调度表达式：" + e.getMessage());
        }
    }

    private static Instant nextRun(String schedule, String timezone, Instant now) {
        try {
            return parse(schedule, timezone, now).nextRunAt();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * 解析结果。
     *
     * @param expression 存库用的调度表达式
     * @param nextRunAt 下一次执行时间
     */
    public record ParsedSchedule(String expression, Instant nextRunAt) {}
}
