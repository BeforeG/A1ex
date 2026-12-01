package io.github.beforeg.a1ex.infra.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("数据目录的创建与可写性")
class DataDirectoryTest {

    @Test
    @DisplayName("创建数据库、files、logs、backups 四个位置")
    void createsExpectedLayout(@TempDir Path tempDir) {
        DataDirectory dataDirectory = DataDirectory.of(tempDir.resolve("我的 数据"));

        dataDirectory.ensureUsable();

        assertThat(dataDirectory.root()).isDirectory();
        assertThat(dataDirectory.filesDir()).isDirectory();
        assertThat(dataDirectory.logsDir()).isDirectory();
        assertThat(dataDirectory.backupsDir()).isDirectory();
        assertThat(dataDirectory.databaseFile()).doesNotExist();
        assertThat(dataDirectory.databaseFile().getFileName().toString()).isEqualTo("agent.db");
    }

    @Test
    @DisplayName("重复调用不会报错")
    void isIdempotent(@TempDir Path tempDir) {
        DataDirectory dataDirectory = DataDirectory.of(tempDir);

        dataDirectory.ensureUsable();
        dataDirectory.ensureUsable();

        assertThat(dataDirectory.filesDir()).isDirectory();
    }

    @Test
    @DisplayName("路径被文件占用时给出可读的错误")
    void failsWhenPathIsAFile(@TempDir Path tempDir) throws Exception {
        Path occupied = tempDir.resolve("agent.db");
        Files.writeString(occupied, "not a directory");

        assertThatThrownBy(() -> DataDirectory.of(occupied).ensureUsable())
                .isInstanceOf(DataDirectoryException.class)
                .hasMessageContaining("被一个文件占用");
    }

    @Test
    @DisplayName("父级不是目录（等价于无权限/不可创建）时报错")
    void failsWhenParentIsNotADirectory(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("plain-file");
        Files.writeString(file, "x");
        DataDirectory dataDirectory = DataDirectory.of(file.resolve("sub"));

        assertThatThrownBy(dataDirectory::ensureUsable)
                .isInstanceOf(DataDirectoryException.class)
                .hasMessageContaining("无法创建数据目录");
    }

    @Test
    @DisplayName("云同步目录只做提示，不影响创建")
    void cloudSyncFolderIsUsableButFlagged(@TempDir Path tempDir) {
        DataDirectory dataDirectory =
                DataDirectory.of(tempDir.resolve("OneDrive").resolve("A1ex 数据"));

        dataDirectory.ensureUsable();

        assertThat(dataDirectory.isUnderCloudSyncFolder()).isTrue();
        assertThat(dataDirectory.root()).isDirectory();
    }
}
