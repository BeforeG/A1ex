package io.github.beforeg.a1ex.infra.plan;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/**
 * {@code plan} 与 {@code plan_step} 表的读写。
 *
 * <p>「重启后不重复执行已完成的写操作」靠这里保证：每步执行前把状态改成 {@code running}、成功后改成 {@code done} 并写入结果； 应用启动时把「执行到一半」的计划标成
 * {@code suspended}，续跑时只挑 {@code pending} 的步骤，已完成的绝不重跑。
 */
public final class PlanRepository {

    private static final String PLAN_COLUMNS =
            "id, conversation_id, goal, status, created_at, updated_at";

    private static final String STEP_COLUMNS =
            "id, ordinal, title, status, result, started_at, finished_at";

    private final DataSource dataSource;

    public PlanRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * 保存一份待确认的计划和它的步骤。
     *
     * @param conversationId 会话 id
     * @param goal 目标
     * @param titles 步骤标题（按顺序）
     * @return 计划 id
     */
    public String savePending(String conversationId, String goal, List<String> titles) {
        String planId = UUID.randomUUID().toString();
        String now = Instant.now().toString();
        try (var connection = dataSource.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try (var insertPlan =
                        connection.prepareStatement(
                                "INSERT INTO plan (id, conversation_id, goal, status, created_at,"
                                        + " updated_at) VALUES (?, ?, ?, ?, ?, ?)")) {
                    insertPlan.setString(1, planId);
                    insertPlan.setString(2, conversationId);
                    insertPlan.setString(3, goal);
                    insertPlan.setString(4, PlanStatus.PENDING.code());
                    insertPlan.setString(5, now);
                    insertPlan.setString(6, now);
                    insertPlan.executeUpdate();
                }
                try (var insertStep =
                        connection.prepareStatement(
                                "INSERT INTO plan_step (id, plan_id, ordinal, title, status)"
                                        + " VALUES (?, ?, ?, ?, ?)")) {
                    for (int index = 0; index < titles.size(); index++) {
                        insertStep.setString(1, UUID.randomUUID().toString());
                        insertStep.setString(2, planId);
                        insertStep.setInt(3, index + 1);
                        insertStep.setString(4, titles.get(index));
                        insertStep.setString(5, StepStatus.PENDING.code());
                        insertStep.addBatch();
                    }
                    insertStep.executeBatch();
                }
                connection.commit();
            } catch (Exception e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
            return planId;
        } catch (Exception e) {
            throw new PlanStoreException("保存计划失败：" + e.getMessage(), e);
        }
    }

    /** 查一份计划（含步骤），不存在返回空。 */
    public Optional<StoredPlan> find(String planId) {
        try (var connection = dataSource.getConnection()) {
            String goal;
            String conversationId;
            String status;
            String createdAt;
            String updatedAt;
            try (var statement =
                    connection.prepareStatement(
                            "SELECT " + PLAN_COLUMNS + " FROM plan WHERE id = ?")) {
                statement.setString(1, planId);
                try (var result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    conversationId = result.getString("conversation_id");
                    goal = result.getString("goal");
                    status = result.getString("status");
                    createdAt = result.getString("created_at");
                    updatedAt = result.getString("updated_at");
                }
            }
            List<StoredStep> steps = new ArrayList<>();
            try (var statement =
                    connection.prepareStatement(
                            "SELECT "
                                    + STEP_COLUMNS
                                    + " FROM plan_step WHERE plan_id = ? ORDER BY ordinal")) {
                statement.setString(1, planId);
                try (var result = statement.executeQuery()) {
                    while (result.next()) {
                        steps.add(mapStep(result));
                    }
                }
            }
            return Optional.of(
                    new StoredPlan(
                            planId,
                            conversationId,
                            goal,
                            PlanStatus.fromCode(status),
                            Instant.parse(createdAt),
                            Instant.parse(updatedAt),
                            List.copyOf(steps)));
        } catch (Exception e) {
            throw new PlanStoreException("读取计划失败：" + e.getMessage(), e);
        }
    }

    /** 某个会话的全部计划（旧的在前面）。 */
    public List<StoredPlan> listByConversation(String conversationId) {
        List<String> ids = new ArrayList<>();
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT id FROM plan WHERE conversation_id = ?"
                                        + " ORDER BY created_at")) {
            statement.setString(1, conversationId);
            try (var result = statement.executeQuery()) {
                while (result.next()) {
                    ids.add(result.getString("id"));
                }
            }
        } catch (Exception e) {
            throw new PlanStoreException("读取计划列表失败：" + e.getMessage(), e);
        }
        List<StoredPlan> plans = new ArrayList<>(ids.size());
        for (String id : ids) {
            find(id).ifPresent(plans::add);
        }
        return List.copyOf(plans);
    }

    /** 修改计划状态。 */
    public void updateStatus(String planId, PlanStatus status) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE plan SET status = ?, updated_at = ? WHERE id = ?")) {
            statement.setString(1, status.code());
            statement.setString(2, Instant.now().toString());
            statement.setString(3, planId);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new PlanStoreException("更新计划状态失败：" + e.getMessage(), e);
        }
    }

    /** 开始执行某一步：改状态为 running 并记开始时间。 */
    public void startStep(String stepId) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE plan_step SET status = ?, started_at = ? WHERE id = ?")) {
            statement.setString(1, StepStatus.RUNNING.code());
            statement.setString(2, Instant.now().toString());
            statement.setString(3, stepId);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new PlanStoreException("更新步骤状态失败：" + e.getMessage(), e);
        }
    }

    /** 某一步执行成功：写入结果并标记 done。 */
    public void finishStep(String stepId, String result) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE plan_step SET status = ?, result = ?, finished_at = ?"
                                        + " WHERE id = ?")) {
            statement.setString(1, StepStatus.DONE.code());
            statement.setString(2, truncate(result));
            statement.setString(3, Instant.now().toString());
            statement.setString(4, stepId);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new PlanStoreException("更新步骤结果失败：" + e.getMessage(), e);
        }
    }

    /** 某一步失败：写入失败原因并标记 failed。 */
    public void failStep(String stepId, String reason) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE plan_step SET status = ?, result = ?, finished_at = ?"
                                        + " WHERE id = ?")) {
            statement.setString(1, StepStatus.FAILED.code());
            statement.setString(2, truncate(reason));
            statement.setString(3, Instant.now().toString());
            statement.setString(4, stepId);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new PlanStoreException("更新步骤状态失败：" + e.getMessage(), e);
        }
    }

    /**
     * 启动时恢复：把「执行到一半」的计划标成挂起、正在执行的步骤标成失败，已完成的步骤保持原样。
     *
     * @return 被挂起的计划数
     */
    public int markInterruptedOnStartup() {
        String now = Instant.now().toString();
        try (var connection = dataSource.getConnection()) {
            int plans;
            try (var statement =
                    connection.prepareStatement(
                            "UPDATE plan SET status = ?, updated_at = ? WHERE status = ?")) {
                statement.setString(1, PlanStatus.SUSPENDED.code());
                statement.setString(2, now);
                statement.setString(3, PlanStatus.RUNNING.code());
                plans = statement.executeUpdate();
            }
            try (var statement =
                    connection.prepareStatement(
                            "UPDATE plan_step SET status = ?, result = ?, finished_at = ?"
                                    + " WHERE status = ?")) {
                statement.setString(1, StepStatus.FAILED.code());
                statement.setString(2, "应用在该步骤执行时退出，可点「继续执行」重试");
                statement.setString(3, now);
                statement.setString(4, StepStatus.RUNNING.code());
                statement.executeUpdate();
            }
            return plans;
        } catch (Exception e) {
            throw new PlanStoreException("恢复计划状态失败：" + e.getMessage(), e);
        }
    }

    private static StoredStep mapStep(ResultSet result) throws SQLException {
        String resultText = result.getString("result");
        String startedAt = result.getString("started_at");
        String finishedAt = result.getString("finished_at");
        return new StoredStep(
                result.getString("id"),
                result.getInt("ordinal"),
                result.getString("title"),
                StepStatus.fromCode(result.getString("status")),
                resultText,
                startedAt == null ? null : Instant.parse(startedAt),
                finishedAt == null ? null : Instant.parse(finishedAt));
    }

    private static String truncate(String text) {
        if (text == null) {
            return null;
        }
        return text.length() <= 4000 ? text : text.substring(0, 4000) + "…";
    }
}
