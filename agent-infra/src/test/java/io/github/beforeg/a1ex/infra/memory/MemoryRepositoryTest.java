package io.github.beforeg.a1ex.infra.memory;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

/** 记忆存储：待确认入库、确认后才算数、去重、删除。 */
@DisplayName("记忆存储")
class MemoryRepositoryTest {

    private static MemoryRepository create(Path databaseFile) {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(databaseFile));
        new DatabaseMigrator(dataSource).migrate();
        return new MemoryRepository(dataSource);
    }

    @Test
    @DisplayName("新记忆是待确认，未确认的不进 listConfirmed")
    void savedAsPending(@TempDir Path tempDir) {
        MemoryRepository memories = create(tempDir.resolve("agent.db"));

        String id = memories.savePending(MemoryKind.PREFERENCE, "用户喜欢简洁的回答");

        MemoryEntry entry = memories.find(id).orElseThrow();
        assertThat(entry.kind()).isEqualTo(MemoryKind.PREFERENCE);
        assertThat(entry.status()).isEqualTo(MemoryStatus.PENDING);
        assertThat(entry.confirmedAt()).isNull();
        assertThat(memories.listConfirmed()).isEmpty();
        assertThat(memories.countByStatus(MemoryStatus.PENDING)).isEqualTo(1);
    }

    @Test
    @DisplayName("确认后进入已确认列表并记下确认时间；拒绝的不算")
    void confirmAndReject(@TempDir Path tempDir) {
        MemoryRepository memories = create(tempDir.resolve("agent.db"));
        String confirmedId = memories.savePending(MemoryKind.PREFERENCE, "用户喜欢简洁的回答");
        String rejectedId = memories.savePending(MemoryKind.FACT, "用户住在火星");

        assertThat(memories.confirm(confirmedId)).isTrue();
        assertThat(memories.reject(rejectedId)).isTrue();

        assertThat(memories.listConfirmed())
                .extracting(MemoryEntry::content)
                .containsExactly("用户喜欢简洁的回答");
        MemoryEntry confirmed = memories.find(confirmedId).orElseThrow();
        assertThat(confirmed.confirmedAt()).isNotNull();
        assertThat(memories.find(rejectedId).orElseThrow().status())
                .isEqualTo(MemoryStatus.REJECTED);
        // 已确认 / 已拒绝的不能再确认一次
        assertThat(memories.confirm(confirmedId)).isFalse();
        assertThat(memories.reject(confirmedId)).isFalse();
    }

    @Test
    @DisplayName("相同内容在待确认或已确认时算重复，被拒绝后可以重新提")
    void detectsActiveDuplicates(@TempDir Path tempDir) {
        MemoryRepository memories = create(tempDir.resolve("agent.db"));
        String id = memories.savePending(MemoryKind.FACT, "用户在做 Java 项目");

        assertThat(memories.existsActiveContent("用户在做 Java 项目")).isTrue();

        memories.reject(id);
        assertThat(memories.existsActiveContent("用户在做 Java 项目")).isFalse();
    }

    @Test
    @DisplayName("删除后查不到，已确认列表同步减少")
    void deleteRemovesEntry(@TempDir Path tempDir) {
        MemoryRepository memories = create(tempDir.resolve("agent.db"));
        String id = memories.savePending(MemoryKind.PREFERENCE, "用户喜欢先看结论");
        memories.confirm(id);

        assertThat(memories.delete(id)).isTrue();

        assertThat(memories.find(id)).isEmpty();
        assertThat(memories.listConfirmed()).isEmpty();
        assertThat(memories.delete(id)).isFalse();
    }
}
