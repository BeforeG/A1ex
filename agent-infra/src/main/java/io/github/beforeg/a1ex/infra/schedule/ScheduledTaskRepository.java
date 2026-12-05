package io.github.beforeg.a1ex.infra.schedule;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** {@code scheduled_task} 与 {@code task_run} 表的读写。 */
public final class ScheduledTaskRepository {

    private final DataSource dataSource;

    public ScheduledTaskRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * 新建任务。
     *
     * @return 任务 id
     */
    public String create(
            String name,
            String prompt,
            String schedule,
            String timezone,
            Instant nextRunAt,
            boolean enabled) {
        String id = UUID.randomUUID().toString();
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "INSERT INTO scheduled_task (id, name, prompt, schedule, timezone,"
                                        + " enabled, next_run_at, created_at)"
                                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, id);
            statement.setString(2, name);
            statement.setString(3, prompt);
            statement.setString(4, schedule);
            statement.setString(5, timezone);
            statement.setInt(6, enabled ? 1 : 0);
            statement.setString(7, nextRunAt == null ? null : nextRunAt.toString());
            statement.setString(8, Instant.now().toString());
            statement.executeUpdate();
            return id;
        } catch (Exception e) {
            throw new ScheduleException("创建定时任务失败：" + e.getMessage(), e);
        }
    }

    /** 全部任务，按创建时间倒序。 */
    public List<ScheduledTask> list() {
        return query("SELECT * FROM scheduled_task ORDER BY created_at DESC", null);
    }

    /** 按 id 查任务。 */
    public Optional<ScheduledTask> find(String id) {
        List<ScheduledTask> tasks = query("SELECT * FROM scheduled_task WHERE id = ?", id);
        return tasks.isEmpty() ? Optional.empty() : Optional.of(tasks.get(0));
    }

    /** 到点需要执行的任务（启用且 next_run_at 不为空且已到期）。 */
    public List<ScheduledTask> due(Instant now) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT * FROM scheduled_task WHERE enabled = 1"
                                        + " AND next_run_at IS NOT NULL AND next_run_at <= ?"
                                        + " ORDER BY next_run_at")) {
            statement.setString(1, now.toString());
            try (var result = statement.executeQuery()) {
                List<ScheduledTask> tasks = new ArrayList<>();
                while (result.next()) {
                    tasks.add(map(result));
                }
                return tasks;
            }
        } catch (Exception e) {
            throw new ScheduleException("读取到期任务失败：" + e.getMessage(), e);
        }
    }

    /** 更新下次执行时间与启用状态。 */
    public void updateNextRun(String id, Instant nextRunAt, boolean enabled) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE scheduled_task SET next_run_at = ?, enabled = ? WHERE id = ?")) {
            statement.setString(1, nextRunAt == null ? null : nextRunAt.toString());
            statement.setInt(2, enabled ? 1 : 0);
            statement.setString(3, id);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new ScheduleException("更新定时任务失败：" + e.getMessage(), e);
        }
    }

    /** 删除任务（执行记录一起删）。 */
    public boolean delete(String id) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement("DELETE FROM scheduled_task WHERE id = ?")) {
            statement.setString(1, id);
            return statement.executeUpdate() > 0;
        } catch (Exception e) {
            throw new ScheduleException("删除定时任务失败：" + e.getMessage(), e);
        }
    }

    /** 开始一次执行，返回执行记录 id。 */
    public String startRun(String taskId) {
        String id = UUID.randomUUID().toString();
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "INSERT INTO task_run (id, task_id, started_at, status)"
                                        + " VALUES (?, ?, ?, 'running')")) {
            statement.setString(1, id);
            statement.setString(2, taskId);
            statement.setString(3, Instant.now().toString());
            statement.executeUpdate();
            return id;
        } catch (Exception e) {
            throw new ScheduleException("记录任务执行失败：" + e.getMessage(), e);
        }
    }

    /** 结束一次执行。 */
    public void finishRun(String runId, String status, String summary) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE task_run SET finished_at = ?, status = ?, summary = ?"
                                        + " WHERE id = ?")) {
            statement.setString(1, Instant.now().toString());
            statement.setString(2, status);
            statement.setString(3, truncate(summary));
            statement.setString(4, runId);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new ScheduleException("更新任务执行失败：" + e.getMessage(), e);
        }
    }

    /** 某个任务的执行记录，最近的在前。 */
    public List<TaskRun> listRuns(String taskId, int limit) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT * FROM task_run WHERE task_id = ?"
                                        + " ORDER BY started_at DESC LIMIT ?")) {
            statement.setString(1, taskId);
            statement.setInt(2, limit);
            try (var result = statement.executeQuery()) {
                List<TaskRun> runs = new ArrayList<>();
                while (result.next()) {
                    runs.add(mapRun(result));
                }
                return runs;
            }
        } catch (Exception e) {
            throw new ScheduleException("读取任务执行记录失败：" + e.getMessage(), e);
        }
    }

    private List<ScheduledTask> query(String sql, String parameter) {
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            if (parameter != null) {
                statement.setString(1, parameter);
            }
            try (var result = statement.executeQuery()) {
                List<ScheduledTask> tasks = new ArrayList<>();
                while (result.next()) {
                    tasks.add(map(result));
                }
                return List.copyOf(tasks);
            }
        } catch (Exception e) {
            throw new ScheduleException("读取定时任务失败：" + e.getMessage(), e);
        }
    }

    private static ScheduledTask map(java.sql.ResultSet result) throws java.sql.SQLException {
        String nextRunAt = result.getString("next_run_at");
        return new ScheduledTask(
                result.getString("id"),
                result.getString("name"),
                result.getString("prompt"),
                result.getString("schedule"),
                result.getString("timezone"),
                result.getInt("enabled") == 1,
                nextRunAt == null ? null : Instant.parse(nextRunAt),
                Instant.parse(result.getString("created_at")));
    }

    private static TaskRun mapRun(java.sql.ResultSet result) throws java.sql.SQLException {
        String finishedAt = result.getString("finished_at");
        return new TaskRun(
                result.getString("id"),
                result.getString("task_id"),
                Instant.parse(result.getString("started_at")),
                finishedAt == null ? null : Instant.parse(finishedAt),
                result.getString("status"),
                result.getString("summary"));
    }

    private static String truncate(String text) {
        if (text == null) {
            return null;
        }
        return text.length() <= 4000 ? text : text.substring(0, 4000) + "…";
    }
}
