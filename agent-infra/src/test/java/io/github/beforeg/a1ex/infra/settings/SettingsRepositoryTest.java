package io.github.beforeg.a1ex.infra.settings;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.infra.config.DataDirectory;
import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

@DisplayName("配置读写")
class SettingsRepositoryTest {

    private static SQLiteDataSource migratedDataSource(Path databaseFile) throws Exception {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(databaseFile));
        new DatabaseMigrator(dataSource).migrate();
        return dataSource;
    }

    @Test
    @DisplayName("写入后能读到，重复写入是更新")
    void putsAndUpdates(@TempDir Path tempDir) throws Exception {
        SettingsRepository settings =
                new SettingsRepository(migratedDataSource(tempDir.resolve("agent.db")));

        settings.put(SettingsKeys.MODEL_NAME, "deepseek-flash");
        assertThat(settings.find(SettingsKeys.MODEL_NAME)).contains("deepseek-flash");

        settings.put(SettingsKeys.MODEL_NAME, "deepseek-pro");
        assertThat(settings.find(SettingsKeys.MODEL_NAME)).contains("deepseek-pro");
        assertThat(settings.findAll()).containsEntry(SettingsKeys.MODEL_NAME, "deepseek-pro");
    }

    @Test
    @DisplayName("没有值时用默认值，空字符串也算没有值")
    void getOrDefault(@TempDir Path tempDir) throws Exception {
        SettingsRepository settings =
                new SettingsRepository(migratedDataSource(tempDir.resolve("agent.db")));

        assertThat(settings.getOrDefault(SettingsKeys.MODEL_NAME, "默认")).isEqualTo("默认");

        settings.put(SettingsKeys.MODEL_NAME, "   ");
        assertThat(settings.getOrDefault(SettingsKeys.MODEL_NAME, "默认")).isEqualTo("默认");
    }

    @Test
    @DisplayName("删除后读不到，重复删除不报错")
    void deleteIsIdempotent(@TempDir Path tempDir) throws Exception {
        SettingsRepository settings =
                new SettingsRepository(migratedDataSource(tempDir.resolve("agent.db")));
        settings.put(SettingsKeys.MODEL_BASE_URL, "https://api.deepseek.com");

        settings.delete(SettingsKeys.MODEL_BASE_URL);
        settings.delete(SettingsKeys.MODEL_BASE_URL);

        assertThat(settings.find(SettingsKeys.MODEL_BASE_URL)).isEmpty();
    }

    @Test
    @DisplayName("工作区列表能保存并读回，目录不存在时自动过滤")
    void workspaceStoreRoundTrip(@TempDir Path tempDir) throws Exception {
        SQLiteDataSource dataSource = migratedDataSource(tempDir.resolve("agent.db"));
        SettingsRepository settings = new SettingsRepository(dataSource);
        WorkspaceStore workspaces = new WorkspaceStore(settings);
        Path existing = Files.createDirectories(tempDir.resolve("我的 工作区"));
        Path removed = Files.createDirectories(tempDir.resolve("要删除的"));

        workspaces.add(existing);
        workspaces.add(removed);
        assertThat(workspaces.list())
                .containsExactly(
                        existing.toAbsolutePath().normalize(),
                        removed.toAbsolutePath().normalize());

        Files.delete(removed);
        assertThat(workspaces.list()).containsExactly(existing.toAbsolutePath().normalize());

        assertThat(workspaces.remove(existing)).isEmpty();
    }

    @Test
    @DisplayName("工作区列表数据损坏时当作空列表，不让设置页打不开")
    void corruptWorkspaceListIsTolerated(@TempDir Path tempDir) throws Exception {
        SettingsRepository settings =
                new SettingsRepository(migratedDataSource(tempDir.resolve("agent.db")));
        settings.put(SettingsKeys.WORKSPACES, "这不是 JSON");
        WorkspaceStore workspaces = new WorkspaceStore(settings);

        assertThat(workspaces.list()).isEmpty();
        // 坏数据不影响后续写入
        workspaces.add(tempDir.getParent());
        assertThat(workspaces.list()).isNotEmpty();
    }

    @Test
    @DisplayName("配置表在初始化后是空的")
    void startsEmpty(@TempDir Path tempDir) throws Exception {
        SettingsRepository settings =
                new SettingsRepository(migratedDataSource(tempDir.resolve("agent.db")));

        assertThat(settings.findAll()).isEmpty();
        assertThat(DataDirectory.of(tempDir).root()).isDirectory();
    }
}
