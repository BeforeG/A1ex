package io.github.beforeg.a1ex.infra.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("数据库迁移")
class DatabaseMigratorTest {

    private static final List<String> EXPECTED_TABLES =
            List.of(
                    "conversation",
                    "message",
                    "tool_audit",
                    "document",
                    "chunk",
                    "memory",
                    "plan",
                    "plan_step",
                    "scheduled_task",
                    "task_run",
                    "notification",
                    "setting",
                    "usage_record");

    private static List<String> tableNames(String jdbcUrl) throws Exception {
        List<String> names = new ArrayList<>();
        try (Connection connection = DriverManager.getConnection(jdbcUrl);
                Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery(
                                "SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name")) {
            while (rows.next()) {
                names.add(rows.getString(1));
            }
        }
        return names;
    }

    @Test
    @DisplayName("空目录自动建库并建出全部业务表")
    void createsAllTables(@TempDir Path tempDir) throws Exception {
        Path databaseFile = tempDir.resolve("代理 数据").resolve("agent.db");
        java.nio.file.Files.createDirectories(databaseFile.getParent());
        String url = SqliteUrls.jdbcUrl(databaseFile);

        int applied = new DatabaseMigrator(url).migrate();

        assertThat(applied).isEqualTo(4);
        assertThat(databaseFile).exists();
        assertThat(tableNames(url)).containsAll(EXPECTED_TABLES);
        // Flyway 自己的版本表
        assertThat(tableNames(url)).contains("flyway_schema_history");
    }

    @Test
    @DisplayName("重复迁移不会重复执行，返回 0")
    void isIdempotent(@TempDir Path tempDir) {
        String url = SqliteUrls.jdbcUrl(tempDir.resolve("agent.db"));

        assertThat(new DatabaseMigrator(url).migrate()).isEqualTo(4);
        assertThat(new DatabaseMigrator(url).migrate()).isZero();
        assertThat(new DatabaseMigrator(url).currentVersion()).isEqualTo("4");
    }

    @Test
    @DisplayName("重建连接后数据仍在")
    void dataSurvivesNewConnection(@TempDir Path tempDir) throws Exception {
        Path databaseFile = tempDir.resolve("agent.db");
        String url = SqliteUrls.jdbcUrl(databaseFile);
        new DatabaseMigrator(url).migrate();

        try (Connection connection = DriverManager.getConnection(url);
                Statement statement = connection.createStatement()) {
            statement.executeUpdate(
                    "INSERT INTO setting (key, value, updated_at) VALUES ('model', 'deepseek-flash', '2026-12-01T10:00:00Z')");
        }

        // 模拟重启：新连接 + 再跑一次迁移
        new DatabaseMigrator(url).migrate();

        try (Connection connection = DriverManager.getConnection(url);
                Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery("SELECT value FROM setting WHERE key = 'model'")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString(1)).isEqualTo("deepseek-flash");
        }
    }

    @Test
    @DisplayName("连接串带上了 WAL、外键与忙等待参数")
    void jdbcUrlCarriesPragmas(@TempDir Path tempDir) {
        String url = SqliteUrls.jdbcUrl(tempDir.resolve("agent.db"));

        assertThat(url).startsWith("jdbc:sqlite:");
        assertThat(url).contains("foreign_keys=on", "journal_mode=WAL", "busy_timeout=5000");
    }

    @Test
    @DisplayName("外键约束真的生效（SQLite 默认不校验）")
    void foreignKeysAreEnforced(@TempDir Path tempDir) throws Exception {
        String url = SqliteUrls.jdbcUrl(tempDir.resolve("agent.db"));
        new DatabaseMigrator(url).migrate();

        try (Connection connection = DriverManager.getConnection(url);
                Statement statement = connection.createStatement()) {
            assertThat(
                            org.assertj.core.api.Assertions.catchThrowable(() ->
                                    statement.executeUpdate(
                                            "INSERT INTO message (id, conversation_id, seq, role, created_at)"
                                                    + " VALUES ('m1', 'not-exist', 1, 'user', '2026-12-01T10:00:00Z')")))
                    .as("插入不存在的会话应触发外键错误")
                    .isNotNull();
        }
    }
}
