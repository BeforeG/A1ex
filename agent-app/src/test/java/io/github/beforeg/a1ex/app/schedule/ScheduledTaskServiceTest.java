package io.github.beforeg.a1ex.app.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.langchain4j.model.chat.ChatModel;
import io.github.beforeg.a1ex.app.chat.ModelSettingsResolver;
import io.github.beforeg.a1ex.core.model.ModelProvider;
import io.github.beforeg.a1ex.core.model.ModelSettings;
import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import io.github.beforeg.a1ex.infra.schedule.ScheduledTaskRepository;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

/** 定时任务执行：到期执行一次、一次性任务执行后停用、周期任务算下一次、失败记原因。 */
@DisplayName("定时任务执行")
class ScheduledTaskServiceTest {

    @TempDir Path tempDir;

    private ScheduledTaskRepository tasks;
    private ChatModel chatModel;
    private ScheduledTaskService service;

    @BeforeEach
    void setUp() {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(tempDir.resolve("agent.db")));
        new DatabaseMigrator(dataSource).migrate();
        tasks = new ScheduledTaskRepository(dataSource);

        chatModel = mock(ChatModel.class);
        ModelProvider provider = mock(ModelProvider.class);
        when(provider.chatModel(org.mockito.ArgumentMatchers.any(ModelSettings.class)))
                .thenReturn(chatModel);
        ModelSettingsResolver resolver = mock(ModelSettingsResolver.class);
        when(resolver.settings()).thenReturn(new ModelSettings("http://x", "sk-test", "m"));
        when(resolver.provider()).thenReturn(provider);
        service = new ScheduledTaskService(tasks, resolver);
    }

    @Test
    @DisplayName("到期的一次性任务执行一次后停用，结果写进执行记录")
    void runsOneTimeTaskOnce() {
        when(chatModel.chat(anyString())).thenReturn("今天的待办：写代码");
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
        when(chatModel.chat(anyString())).thenReturn("周报内容");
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
        when(chatModel.chat(anyString())).thenThrow(new RuntimeException("网络错误"));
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
}
