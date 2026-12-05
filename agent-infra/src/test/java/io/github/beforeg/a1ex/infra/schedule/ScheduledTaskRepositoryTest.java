package io.github.beforeg.a1ex.infra.schedule;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

/** 定时任务存储：到期查询、下次时间、执行记录。 */
@DisplayName("定时任务存储")
class ScheduledTaskRepositoryTest {

    private static ScheduledTaskRepository create(Path databaseFile) {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(databaseFile));
        new DatabaseMigrator(dataSource).migrate();
        return new ScheduledTaskRepository(dataSource);
    }

    @Test
    @DisplayName("到期查询只返回启用且时间已到的任务；更新和删除生效")
    void dueTasksAndUpdates(@TempDir Path tempDir) {
        ScheduledTaskRepository tasks = create(tempDir.resolve("agent.db"));
        Instant now = Instant.parse("2026-12-05T10:00:00Z");
        String dueId =
                tasks.create(
                        "早报",
                        "总结今天的待办",
                        "0 0 9 * * *",
                        "Asia/Shanghai",
                        now.minusSeconds(60),
                        true);
        String futureId =
                tasks.create(
                        "周报",
                        "总结本周",
                        "0 0 18 * * FRI",
                        "Asia/Shanghai",
                        now.plusSeconds(3600),
                        true);
        String disabledId =
                tasks.create(
                        "停用", "x", "0 0 9 * * *", "Asia/Shanghai", now.minusSeconds(60), false);

        assertThat(tasks.due(now)).extracting(ScheduledTask::id).containsExactly(dueId);

        tasks.updateNextRun(dueId, now.plusSeconds(86400), true);
        assertThat(tasks.due(now)).isEmpty();
        assertThat(tasks.find(dueId).orElseThrow().nextRunAt()).isEqualTo(now.plusSeconds(86400));

        assertThat(tasks.delete(disabledId)).isTrue();
        assertThat(tasks.find(disabledId)).isEmpty();
        assertThat(tasks.list()).hasSize(2);
        assertThat(tasks.find(futureId).orElseThrow().name()).isEqualTo("周报");
    }

    @Test
    @DisplayName("执行记录先 running 后 done/failed，按时间倒序返回")
    void recordsRuns(@TempDir Path tempDir) {
        ScheduledTaskRepository tasks = create(tempDir.resolve("agent.db"));
        String taskId =
                tasks.create("任务", "提示", "0 0 9 * * *", "Asia/Shanghai", Instant.now(), true);

        String first = tasks.startRun(taskId);
        tasks.finishRun(first, "done", "摘要一");
        String second = tasks.startRun(taskId);
        tasks.finishRun(second, "failed", "网络错误");

        var runs = tasks.listRuns(taskId, 10);
        assertThat(runs).hasSize(2);
        assertThat(runs.get(0).id()).isEqualTo(second);
        assertThat(runs.get(0).status()).isEqualTo("failed");
        assertThat(runs.get(0).summary()).contains("网络错误");
        assertThat(runs.get(0).finishedAt()).isNotNull();
        assertThat(runs.get(1).status()).isEqualTo("done");
    }
}
