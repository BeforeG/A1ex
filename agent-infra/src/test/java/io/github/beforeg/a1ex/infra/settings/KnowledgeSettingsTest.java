package io.github.beforeg.a1ex.infra.settings;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

/** 知识库开关：默认开启，改过之后另一个实例也能读到。 */
@DisplayName("知识库开关")
class KnowledgeSettingsTest {

    private static KnowledgeSettings create(Path databaseFile) {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(databaseFile));
        new DatabaseMigrator(dataSource).migrate();
        return new KnowledgeSettings(new SettingsRepository(dataSource));
    }

    @Test
    @DisplayName("没设置过时默认开启")
    void defaultsToEnabled(@TempDir Path tempDir) {
        assertThat(create(tempDir.resolve("agent.db")).isEnabled()).isTrue();
    }

    @Test
    @DisplayName("关掉后新的实例读到的还是关闭，再打开也能持久化")
    void persistsSwitch(@TempDir Path tempDir) {
        Path databaseFile = tempDir.resolve("agent.db");
        create(databaseFile).setEnabled(false);

        assertThat(create(databaseFile).isEnabled()).isFalse();

        create(databaseFile).setEnabled(true);
        assertThat(create(databaseFile).isEnabled()).isTrue();
    }
}
