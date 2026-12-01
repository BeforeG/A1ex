package io.github.beforeg.a1ex.app.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.app.A1exApplication;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import java.nio.file.Path;
import java.util.function.Consumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

/** 启动真实应用上下文，验证建库、建表、以及「重启后数据还在」。 */
@DisplayName("数据库装配")
class DatabaseWiringTest {

    private static void withContext(
            Path configDir, Path dataDir, Consumer<ConfigurableApplicationContext> body) {
        SpringApplication application = new SpringApplication(A1exApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        try (ConfigurableApplicationContext context =
                application.run(
                        "--server.port=0",
                        "--a1ex.config-dir=" + configDir,
                        "--data-dir=" + dataDir)) {
            body.accept(context);
        }
    }

    @Test
    @DisplayName("空目录启动后自动建库建表")
    void createsDatabaseAndTables(@TempDir Path tempDir) {
        Path configDir = tempDir.resolve(".a1ex");
        Path dataDir = tempDir.resolve("数据 目录");

        withContext(
                configDir,
                dataDir,
                context -> {
                    DataDirectory directory = context.getBean(DataDirectory.class);
                    assertThat(directory.databaseFile()).isRegularFile();

                    JdbcClient jdbc = context.getBean(JdbcClient.class);
                    Long conversations =
                            jdbc.sql("SELECT COUNT(*) FROM conversation")
                                    .query(Long.class)
                                    .single();
                    Long migrations =
                            jdbc.sql("SELECT COUNT(*) FROM flyway_schema_history")
                                    .query(Long.class)
                                    .single();

                    assertThat(conversations).isZero();
                    assertThat(migrations).isEqualTo(1L);
                });
    }

    @Test
    @DisplayName("重启后数据还在，迁移不会重复执行")
    void dataSurvivesRestart(@TempDir Path tempDir) {
        Path configDir = tempDir.resolve(".a1ex");
        Path dataDir = tempDir.resolve("数据 目录");

        withContext(
                configDir,
                dataDir,
                context -> {
                    JdbcClient jdbc = context.getBean(JdbcClient.class);
                    jdbc.sql(
                                    "INSERT INTO setting (key, value, updated_at)"
                                            + " VALUES ('model', 'deepseek-flash', '2026-12-01T10:00:00Z')")
                            .update();
                });

        // 第二次启动：同一个数据目录
        withContext(
                configDir,
                dataDir,
                context -> {
                    JdbcClient jdbc = context.getBean(JdbcClient.class);
                    String model =
                            jdbc.sql("SELECT value FROM setting WHERE key = 'model'")
                                    .query(String.class)
                                    .single();
                    Long migrations =
                            jdbc.sql("SELECT COUNT(*) FROM flyway_schema_history")
                                    .query(Long.class)
                                    .single();

                    assertThat(model).isEqualTo("deepseek-flash");
                    assertThat(migrations).isEqualTo(1L);
                });
    }

    @Test
    @DisplayName("外键约束在应用连接上生效：插入不存在的会话会失败")
    void foreignKeyIsEnforced(@TempDir Path tempDir) {
        Path configDir = tempDir.resolve(".a1ex");
        Path dataDir = tempDir.resolve("数据");

        withContext(
                configDir,
                dataDir,
                context -> {
                    JdbcClient jdbc = context.getBean(JdbcClient.class);
                    org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                                    jdbc.sql(
                                                    "INSERT INTO message (id, conversation_id, seq, role, created_at)"
                                                            + " VALUES ('m1', 'missing', 1, 'user', '2026-12-01T10:00:00Z')")
                                            .update())
                            .as("外键未生效说明 PRAGMA foreign_keys 没打开")
                            .hasStackTraceContaining("FOREIGN KEY");
                });
    }
}
