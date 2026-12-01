package io.github.beforeg.a1ex.app.memory;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import io.github.beforeg.a1ex.infra.memory.MemoryKind;
import io.github.beforeg.a1ex.infra.memory.MemoryRepository;
import io.github.beforeg.a1ex.infra.settings.MemorySettings;
import io.github.beforeg.a1ex.infra.settings.SettingsRepository;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

/** 画像注入：未确认不生效、删除后立即消失、总开关关掉不注入。 */
@DisplayName("画像注入")
class MemoryProfileServiceTest {

    @TempDir Path tempDir;

    private MemoryRepository memories;
    private MemorySettings memorySettings;
    private MemoryProfileService service;

    @BeforeEach
    void setUp() {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(tempDir.resolve("agent.db")));
        new DatabaseMigrator(dataSource).migrate();
        memories = new MemoryRepository(dataSource);
        memorySettings = new MemorySettings(new SettingsRepository(dataSource));
        service = new MemoryProfileService(memories, memorySettings);
    }

    @Test
    @DisplayName("没有已确认记忆时没有画像")
    void emptyWithoutConfirmed() {
        assertThat(service.blockFor("你好")).isEmpty();
    }

    @Test
    @DisplayName("待确认记忆不会进入画像")
    void pendingIsNotInjected() {
        memories.savePending(MemoryKind.PREFERENCE, "用户喜欢简洁的回答");

        assertThat(service.blockFor("你好")).isEmpty();
    }

    @Test
    @DisplayName("已确认记忆进入画像，删除后立刻消失")
    void confirmedAppearsUntilDeleted() {
        String id = memories.savePending(MemoryKind.PREFERENCE, "用户喜欢简洁的回答");
        memories.confirm(id);

        Optional<String> block = service.blockFor("回答请简洁");
        assertThat(block).isPresent();
        assertThat(block.orElseThrow()).contains("用户喜欢简洁的回答");

        memories.delete(id);
        assertThat(service.blockFor("回答请简洁")).isEmpty();
    }

    @Test
    @DisplayName("总开关关掉后不注入画像")
    void respectsSwitch() {
        String id = memories.savePending(MemoryKind.PREFERENCE, "用户喜欢简洁的回答");
        memories.confirm(id);
        memorySettings.setEnabled(false);

        assertThat(service.blockFor("你好")).isEmpty();
    }
}
