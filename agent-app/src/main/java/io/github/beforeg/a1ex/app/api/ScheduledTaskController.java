package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.schedule.ScheduledTaskService;
import io.github.beforeg.a1ex.infra.schedule.ScheduledTask;
import io.github.beforeg.a1ex.infra.schedule.ScheduledTaskRepository;
import io.github.beforeg.a1ex.infra.schedule.TaskRun;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 定时任务接口：列表、创建、删除、立即执行、执行记录。 */
@RestController
@RequestMapping("/api/scheduled-tasks")
public class ScheduledTaskController {

    private final ScheduledTaskRepository tasks;
    private final ScheduledTaskService service;

    public ScheduledTaskController(ScheduledTaskRepository tasks, ScheduledTaskService service) {
        this.tasks = tasks;
        this.service = service;
    }

    /** 全部任务。 */
    @GetMapping
    public List<TaskView> list() {
        return tasks.list().stream().map(ScheduledTaskController::view).toList();
    }

    /** 新建任务。`schedule` 可以是 Spring 六段 cron，也可以是 `ONCE:&lt;ISO 时间&gt;`。 */
    @PostMapping
    public TaskView create(@RequestBody CreateRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("任务名称不能为空");
        }
        if (request.prompt() == null || request.prompt().isBlank()) {
            throw new IllegalArgumentException("提示词不能为空");
        }
        if (request.name().length() > 60 || request.prompt().length() > 2000) {
            throw new IllegalArgumentException("任务名称最多 60 字，提示词最多 2000 字");
        }
        String timezone = request.timezone() == null ? "" : request.timezone();
        ScheduledTaskService.ParsedSchedule parsed =
                ScheduledTaskService.parse(request.schedule(), timezone, Instant.now());
        String id =
                tasks.create(
                        request.name().strip(),
                        request.prompt().strip(),
                        parsed.expression(),
                        timezone.isBlank()
                                ? ScheduledTaskService.DEFAULT_TIMEZONE
                                : timezone.strip(),
                        parsed.nextRunAt(),
                        true);
        return view(tasks.find(id).orElseThrow());
    }

    /** 删除任务（执行记录一起删）。 */
    @DeleteMapping("/{id}")
    public Map<String, Boolean> delete(@PathVariable String id) {
        if (!tasks.delete(id)) {
            throw new IllegalArgumentException("任务不存在：" + id);
        }
        return Map.of("deleted", true);
    }

    /** 立即执行一次（不改调度）。 */
    @PostMapping("/{id}/run")
    public TaskRun runNow(@PathVariable String id) {
        return service.runNow(id);
    }

    /** 最近的执行记录。 */
    @GetMapping("/{id}/runs")
    public List<TaskRun> runs(@PathVariable String id) {
        if (tasks.find(id).isEmpty()) {
            throw new IllegalArgumentException("任务不存在：" + id);
        }
        return tasks.listRuns(id, 20);
    }

    private static TaskView view(ScheduledTask task) {
        return new TaskView(
                task.id(),
                task.name(),
                task.prompt(),
                task.schedule(),
                task.timezone(),
                task.enabled(),
                task.oneTime(),
                task.nextRunAt() == null ? null : task.nextRunAt().toString(),
                task.createdAt().toString());
    }

    /**
     * 任务视图。
     *
     * @param id 任务 id
     * @param name 名称
     * @param prompt 提示词
     * @param schedule 调度表达式
     * @param timezone 时区
     * @param enabled 是否启用
     * @param oneTime 是否一次性
     * @param nextRunAt 下次执行时间
     * @param createdAt 创建时间
     */
    public record TaskView(
            String id,
            String name,
            String prompt,
            String schedule,
            String timezone,
            boolean enabled,
            boolean oneTime,
            String nextRunAt,
            String createdAt) {}

    /**
     * 新建任务请求。
     *
     * @param name 名称
     * @param prompt 提示词
     * @param schedule 调度表达式（cron 或 ONCE:ISO）
     * @param timezone 时区
     */
    public record CreateRequest(String name, String prompt, String schedule, String timezone) {}
}
