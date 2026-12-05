package io.github.beforeg.a1ex.infra.plan;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

/** 计划持久化：步骤状态、启动恢复、已完成的步骤不被重跑。 */
@DisplayName("计划存储")
class PlanRepositoryTest {

    private static PlanRepository create(Path databaseFile) {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(databaseFile));
        new DatabaseMigrator(dataSource).migrate();
        return new PlanRepository(dataSource);
    }

    /** 建一条对话，计划表有外键。 */
    private static void createConversation(Path databaseFile, String conversationId) {
        try (var connection =
                java.sql.DriverManager.getConnection(SqliteUrls.jdbcUrl(databaseFile))) {
            connection
                    .createStatement()
                    .executeUpdate(
                            "INSERT INTO conversation (id, title, created_at, updated_at)"
                                    + " VALUES ('"
                                    + conversationId
                                    + "', 't', '2026-12-01T00:00:00Z', '2026-12-01T00:00:00Z')");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("保存后能按 id 与会话查到，步骤从 pending 开始")
    void savesPlanWithSteps(@TempDir Path tempDir) {
        Path databaseFile = tempDir.resolve("agent.db");
        PlanRepository plans = create(databaseFile);
        createConversation(databaseFile, "c1");

        String planId = plans.savePending("c1", "整理笔记", List.of("列出文件", "汇总内容"));

        StoredPlan plan = plans.find(planId).orElseThrow();
        assertThat(plan.conversationId()).isEqualTo("c1");
        assertThat(plan.status()).isEqualTo(PlanStatus.PENDING);
        assertThat(plan.steps()).hasSize(2);
        assertThat(plan.steps()).extracting(StoredStep::title).containsExactly("列出文件", "汇总内容");
        assertThat(plan.steps()).extracting(StoredStep::status).containsOnly(StepStatus.PENDING);
        assertThat(plans.listByConversation("c1")).hasSize(1);
    }

    @Test
    @DisplayName("步骤先 running 后 done，结果落库；失败记原因")
    void updatesStepStates(@TempDir Path tempDir) {
        Path databaseFile = tempDir.resolve("agent.db");
        PlanRepository plans = create(databaseFile);
        createConversation(databaseFile, "c1");
        String planId = plans.savePending("c1", "目标", List.of("一", "二"));
        StoredPlan plan = plans.find(planId).orElseThrow();
        StoredStep first = plan.steps().get(0);
        StoredStep second = plan.steps().get(1);

        plans.updateStatus(planId, PlanStatus.RUNNING);
        plans.startStep(first.id());
        plans.finishStep(first.id(), "第一步的结果");
        plans.startStep(second.id());
        plans.failStep(second.id(), "网络错误");
        plans.updateStatus(planId, PlanStatus.FAILED);

        StoredPlan updated = plans.find(planId).orElseThrow();
        assertThat(updated.status()).isEqualTo(PlanStatus.FAILED);
        assertThat(updated.steps().get(0).status()).isEqualTo(StepStatus.DONE);
        assertThat(updated.steps().get(0).result()).isEqualTo("第一步的结果");
        assertThat(updated.steps().get(0).finishedAt()).isNotNull();
        assertThat(updated.steps().get(1).status()).isEqualTo(StepStatus.FAILED);
        assertThat(updated.steps().get(1).result()).contains("网络错误");
        assertThat(updated.hasPendingSteps()).isFalse();
    }

    @Test
    @DisplayName("启动恢复：执行中的计划标挂起、执行中的步骤标失败，已完成的步骤保持不动")
    void recoversInterruptedPlan(@TempDir Path tempDir) {
        Path databaseFile = tempDir.resolve("agent.db");
        PlanRepository plans = create(databaseFile);
        createConversation(databaseFile, "c1");
        String planId = plans.savePending("c1", "目标", List.of("一", "二", "三"));
        StoredPlan plan = plans.find(planId).orElseThrow();
        plans.updateStatus(planId, PlanStatus.RUNNING);
        plans.startStep(plan.steps().get(0).id());
        plans.finishStep(plan.steps().get(0).id(), "已经做完的写操作");
        plans.startStep(plan.steps().get(1).id());

        int suspended = plans.markInterruptedOnStartup();

        assertThat(suspended).isEqualTo(1);
        StoredPlan recovered = plans.find(planId).orElseThrow();
        assertThat(recovered.status()).isEqualTo(PlanStatus.SUSPENDED);
        assertThat(recovered.steps().get(0).status()).isEqualTo(StepStatus.DONE);
        assertThat(recovered.steps().get(0).result()).isEqualTo("已经做完的写操作");
        assertThat(recovered.steps().get(1).status()).isEqualTo(StepStatus.FAILED);
        assertThat(recovered.steps().get(2).status()).isEqualTo(StepStatus.PENDING);
        assertThat(recovered.hasPendingSteps()).isTrue();
    }
}
