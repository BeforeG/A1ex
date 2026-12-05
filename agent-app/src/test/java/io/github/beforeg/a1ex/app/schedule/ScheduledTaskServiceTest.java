package io.github.beforeg.a1ex.app.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import io.github.beforeg.a1ex.app.chat.ModelSettingsResolver;
import io.github.beforeg.a1ex.app.notification.NotificationService;
import io.github.beforeg.a1ex.core.model.ModelProvider;
import io.github.beforeg.a1ex.core.model.ModelSettings;
import io.github.beforeg.a1ex.core.tool.A1exTool;
import io.github.beforeg.a1ex.core.tool.PermissionPolicy;
import io.github.beforeg.a1ex.core.tool.ToolRegistry;
import io.github.beforeg.a1ex.core.tool.ToolRisk;
import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import io.github.beforeg.a1ex.infra.notification.NotificationRepository;
import io.github.beforeg.a1ex.infra.schedule.ScheduledTaskRepository;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

/** 定时任务执行：到期执行一次、一次性任务执行后停用、周期任务算下一次、失败记原因、写操作被挂起。 */
@DisplayName("定时任务执行")
class ScheduledTaskServiceTest {

    @TempDir Path tempDir;

    private ScheduledTaskRepository tasks;
    private NotificationRepository notificationRepository;
    private NotificationService notifications;
    private ChatModel chatModel;
    private io.github.beforeg.a1ex.infra.auth.UserRepository authUsers;
    private ScheduledTaskService service;
    private final AtomicInteger writeCalls = new AtomicInteger();

    @BeforeEach
    void setUp() {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(tempDir.resolve("agent.db")));
        new DatabaseMigrator(dataSource).migrate();
        tasks = new ScheduledTaskRepository(dataSource);
        notificationRepository = new NotificationRepository(dataSource);
        notifications = new NotificationService(notificationRepository);
        authUsers = mock(io.github.beforeg.a1ex.infra.auth.UserRepository.class);
        when(authUsers.list())
                .thenReturn(
                        java.util.List.of(
                                new io.github.beforeg.a1ex.infra.auth.AppUser(
                                        "u1",
                                        "tester",
                                        "hash",
                                        null,
                                        io.github.beforeg.a1ex.infra.auth.UserRole.USER,
                                        true,
                                        Instant.now(),
                                        null)));

        chatModel = mock(ChatModel.class);
        ModelProvider provider = mock(ModelProvider.class);
        when(provider.chatModel(any(ModelSettings.class))).thenReturn(chatModel);
        ModelSettingsResolver resolver = mock(ModelSettingsResolver.class);
        when(resolver.settings()).thenReturn(new ModelSettings("http://x", "sk-test", "m"));
        when(resolver.provider()).thenReturn(provider);
        service =
                new ScheduledTaskService(
                        tasks,
                        resolver,
                        ToolRegistry.empty(),
                        new PermissionPolicy(),
                        notifications,
                        authUsers);
    }

    private static ChatResponse text(String text) {
        return ChatResponse.builder().aiMessage(AiMessage.builder().text(text).build()).build();
    }

    private static ChatResponse toolRequest(String name) {
        ToolExecutionRequest request =
                ToolExecutionRequest.builder().id("call-1").name(name).arguments("{}").build();
        return ChatResponse.builder()
                .aiMessage(
                        AiMessage.builder()
                                .toolExecutionRequests(java.util.List.of(request))
                                .build())
                .build();
    }

    @Test
    @DisplayName("到期的一次性任务执行一次后停用，结果写进执行记录")
    void runsOneTimeTaskOnce() {
        when(chatModel.chat(any(ChatRequest.class))).thenReturn(text("今天的待办：写代码"));
        String taskId =
                tasks.create(
                        "早报",
                        "总结今天的待办",
                        "ONCE:2026-12-05T09:00:00Z",
                        "Asia/Shanghai",
                        Instant.now().minusSeconds(60),
                        true);

        int ran = service.runDue();

        assertThat(ran).isEqualTo(1);
        var runs = tasks.listRuns(taskId, 10);
        assertThat(runs).hasSize(1);
        assertThat(runs.get(0).status()).isEqualTo("done");
        assertThat(runs.get(0).summary()).contains("今天的待办");
        var task = tasks.find(taskId).orElseThrow();
        assertThat(task.enabled()).isFalse();
        assertThat(task.nextRunAt()).isNull();
    }

    @Test
    @DisplayName("错过的周期任务只补执行一次，然后算出下一次（不会连续补跑）")
    void catchesUpOnceForCronTask() {
        when(chatModel.chat(any(ChatRequest.class))).thenReturn(text("周报内容"));
        String taskId =
                tasks.create(
                        "周报",
                        "总结本周",
                        "0 0 9 * * *",
                        "Asia/Shanghai",
                        Instant.now().minusSeconds(3600),
                        true);

        assertThat(service.runDue()).isEqualTo(1);
        assertThat(service.runDue()).isZero();

        assertThat(tasks.listRuns(taskId, 10)).hasSize(1);
        var task = tasks.find(taskId).orElseThrow();
        assertThat(task.enabled()).isTrue();
        assertThat(task.nextRunAt()).isAfter(Instant.now());
    }

    @Test
    @DisplayName("模型调用失败时记录 failed 和原因，周期任务继续排下一次")
    void recordsFailure() {
        when(chatModel.chat(any(ChatRequest.class))).thenThrow(new RuntimeException("网络错误"));
        String taskId =
                tasks.create(
                        "任务",
                        "提示",
                        "0 0 9 * * *",
                        "Asia/Shanghai",
                        Instant.now().minusSeconds(60),
                        true);

        service.runDue();

        var runs = tasks.listRuns(taskId, 10);
        assertThat(runs.get(0).status()).isEqualTo("failed");
        assertThat(runs.get(0).summary()).contains("网络错误");
        assertThat(tasks.find(taskId).orElseThrow().enabled()).isTrue();
    }

    @Test
    @DisplayName("调度表达式：cron 算出未来时间，ONCE 直接用给定时间，非法表达式报错")
    void parsesSchedules() {
        Instant now = Instant.parse("2026-12-05T10:00:00Z");

        var cron = ScheduledTaskService.parse("0 0 9 * * *", "Asia/Shanghai", now);
        assertThat(cron.nextRunAt()).isAfter(now);
        assertThat(cron.expression()).isEqualTo("0 0 9 * * *");

        var once = ScheduledTaskService.parse("ONCE:2026-12-06T09:00:00Z", "Asia/Shanghai", now);
        assertThat(once.nextRunAt()).isEqualTo(Instant.parse("2026-12-06T09:00:00Z"));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> ScheduledTaskService.parse("不是调度", "Asia/Shanghai", now))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("无人值守时写操作被挂起：不执行、发通知，结果里说明")
    void suspendsWritesWhenUnattended() {
        A1exTool writeTool =
                new A1exTool() {
                    @Override
                    public String name() {
                        return "write_file";
                    }

                    @Override
                    public String description() {
                        return "写文件";
                    }

                    @Override
                    public ToolRisk risk() {
                        return ToolRisk.WRITE;
                    }

                    @Override
                    public ToolSpecification specification() {
                        return ToolSpecification.builder()
                                .name("write_file")
                                .description("写文件")
                                .build();
                    }

                    @Override
                    public String execute(Map<String, Object> arguments) {
                        writeCalls.incrementAndGet();
                        return "已写入";
                    }

                    @Override
                    public Optional<io.github.beforeg.a1ex.core.tool.ToolPreview> preview(
                            Map<String, Object> arguments) {
                        return Optional.empty();
                    }
                };
        ScheduledTaskService withTools =
                new ScheduledTaskService(
                        tasks,
                        resolverOf(),
                        new ToolRegistry(java.util.List.of(writeTool)),
                        new PermissionPolicy(),
                        notifications,
                        authUsers);
        when(chatModel.chat(any(ChatRequest.class)))
                .thenReturn(toolRequest("write_file"))
                .thenReturn(text("写操作需要你手动处理"));
        String taskId =
                tasks.create(
                        "写任务",
                        "把待办写进文件",
                        "ONCE:2026-12-05T09:00:00Z",
                        "Asia/Shanghai",
                        Instant.now().minusSeconds(60),
                        true);

        withTools.runDue();

        assertThat(writeCalls.get()).isZero();
        assertThat(notificationRepository.list(10)).hasSize(1);
        assertThat(notificationRepository.list(10).get(0).title()).contains("写操作被挂起");
        var run = tasks.listRuns(taskId, 10).get(0);
        assertThat(run.status()).isEqualTo("done");
        assertThat(run.summary()).contains("手动处理");
        verify(chatModel, never()).chat(anyString());
    }

    private ModelSettingsResolver resolverOf() {
        ModelProvider provider = mock(ModelProvider.class);
        when(provider.chatModel(any(ModelSettings.class))).thenReturn(chatModel);
        ModelSettingsResolver resolver = mock(ModelSettingsResolver.class);
        when(resolver.settings()).thenReturn(new ModelSettings("http://x", "sk-test", "m"));
        when(resolver.provider()).thenReturn(provider);
        return resolver;
    }
}
