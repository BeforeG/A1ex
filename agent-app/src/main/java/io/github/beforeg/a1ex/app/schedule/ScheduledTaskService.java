package io.github.beforeg.a1ex.app.schedule;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import io.github.beforeg.a1ex.app.chat.ModelSettingsResolver;
import io.github.beforeg.a1ex.app.notification.NotificationService;
import io.github.beforeg.a1ex.core.model.ModelSettings;
import io.github.beforeg.a1ex.core.tool.A1exTool;
import io.github.beforeg.a1ex.core.tool.PermissionPolicy;
import io.github.beforeg.a1ex.core.tool.ToolRegistry;
import io.github.beforeg.a1ex.core.tool.ToolRisk;
import io.github.beforeg.a1ex.infra.schedule.ScheduledTask;
import io.github.beforeg.a1ex.infra.schedule.ScheduledTaskRepository;
import io.github.beforeg.a1ex.infra.schedule.TaskRun;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 无人值守执行最多几轮模型调用。 */
    static final int MAX_UNATTENDED_STEPS = 10;

    /** 默认时区。 */
    public static final String DEFAULT_TIMEZONE = "Asia/Shanghai";

    private final ScheduledTaskRepository tasks;
    private final ModelSettingsResolver resolver;
    private final ToolRegistry tools;
    private final PermissionPolicy permissionPolicy;
    private final NotificationService notifications;

    /** 中心库里的账号列表：定时任务要按账号逐个执行，读写各自的库。 */
    private final io.github.beforeg.a1ex.infra.auth.UserRepository authUsers;

    private final AtomicBoolean executing = new AtomicBoolean(false);

    public ScheduledTaskService(
            ScheduledTaskRepository tasks,
            ModelSettingsResolver resolver,
            ToolRegistry tools,
            PermissionPolicy permissionPolicy,
            NotificationService notifications,
            io.github.beforeg.a1ex.infra.auth.UserRepository authUsers) {
        this.tasks = tasks;
        this.resolver = resolver;
        this.tools = tools;
        this.permissionPolicy = permissionPolicy;
        this.notifications = notifications;
        this.authUsers = authUsers;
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
            int executed = 0;
            for (var user : authUsers.list()) {
                if (!user.enabled()) {
                    continue;
                }
                executed +=
                        io.github.beforeg.a1ex.infra.db.UserContext.callAs(
                                user.id(),
                                () -> {
                                    List<ScheduledTask> due = tasks.due(Instant.now());
                                    for (ScheduledTask task : due) {
                                        execute(task);
                                    }
                                    return due.size();
                                });
            }
            return executed;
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
            String answer = runUnattended(model, task);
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

    /**
     * 无人值守执行：允许只读工具；写/删除工具不执行，改为发通知并把「已挂起」告诉模型。
     *
     * <p>这样定时任务里不会偷偷改文件（验收：写操作被挂起而非执行）。
     */
    private String runUnattended(ChatModel model, ScheduledTask task) {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(
                SystemMessage.from(
                        "你正在执行一个无人值守的定时任务。可以读取信息（查时间、读文件、抓网页等）；"
                                + "写入或删除操作会被系统挂起、不会执行，请不要假装已经完成，"
                                + "在结果里说明哪些写操作需要用户手动处理。\n\n任务："
                                + task.prompt()));
        for (int step = 1; step <= MAX_UNATTENDED_STEPS; step++) {
            ChatRequest.Builder builder = ChatRequest.builder().messages(List.copyOf(messages));
            if (!tools.isEmpty()) {
                builder.toolSpecifications(tools.specifications());
            }
            ChatResponse response = model.chat(builder.build());
            AiMessage ai = response.aiMessage();
            messages.add(ai);
            List<ToolExecutionRequest> requests = ai.toolExecutionRequests();
            if (requests == null || requests.isEmpty()) {
                return ai.text();
            }
            for (ToolExecutionRequest request : requests) {
                messages.add(runUnattendedTool(task, request));
            }
        }
        throw new IllegalStateException("无人值守执行超过步数上限（" + MAX_UNATTENDED_STEPS + " 步）");
    }

    /** 无人值守时执行一个工具：只读放行，写/删除挂起并发通知。 */
    private ToolExecutionResultMessage runUnattendedTool(
            ScheduledTask task, ToolExecutionRequest request) {
        A1exTool tool = tools.find(request.name()).orElse(null);
        if (tool == null) {
            return ToolExecutionResultMessage.from(request, "没有这个工具：" + request.name());
        }
        if (tool.risk() != ToolRisk.READ || permissionPolicy.decide(tool).needsConfirmation()) {
            String title = "定时任务「" + task.name() + "」有写操作被挂起";
            String body =
                    "工具 "
                            + tool.name()
                            + " 的参数："
                            + request.arguments()
                            + "。无人值守模式下写操作不会执行，请到应用里手动处理。";
            notifications.notify(NotificationService.KIND_SCHEDULED_WRITE_SUSPENDED, title, body);
            return ToolExecutionResultMessage.from(request, "无人值守执行：写操作已挂起，未执行。已通知用户手动处理。");
        }
        try {
            return ToolExecutionResultMessage.from(
                    request, tool.execute(parseArguments(request.arguments())));
        } catch (RuntimeException e) {
            return ToolExecutionResultMessage.from(request, "工具执行失败：" + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseArguments(String arguments) {
        if (arguments == null || arguments.isBlank()) {
            return Map.of();
        }
        try {
            return MAPPER.readValue(arguments, Map.class);
        } catch (Exception e) {
            return Map.of();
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
