package io.github.beforeg.a1ex.infra.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("更换数据目录")
class DataDirectoryMoverTest {

    private static DataDirectory seededDataDirectory(Path root) throws Exception {
        DataDirectory dataDirectory = DataDirectory.of(root);
        dataDirectory.ensureUsable();
        Files.writeString(dataDirectory.databaseFile(), "sqlite-content", StandardCharsets.UTF_8);
        Files.writeString(
                dataDirectory.filesDir().resolve("笔记 一.md"), "内容一", StandardCharsets.UTF_8);
        Files.createDirectories(dataDirectory.filesDir().resolve("子目录"));
        Files.writeString(
                dataDirectory.filesDir().resolve("子目录").resolve("笔记二.txt"),
                "content-two",
                StandardCharsets.UTF_8);
        Files.writeString(
                dataDirectory.logsDir().resolve("app.log"), "log-line", StandardCharsets.UTF_8);
        return dataDirectory;
    }

    @Test
    @DisplayName("复制全部文件、校验通过后改写 bootstrap.json，旧目录保留")
    void copiesVerifiesAndSwitches(@TempDir Path tempDir) throws Exception {
        Path configDir = tempDir.resolve(".a1ex");
        BootstrapConfigStore bootstrap = new BootstrapConfigStore(configDir);
        DataDirectory current = seededDataDirectory(tempDir.resolve("旧 数据"));
        DataDirectory target = DataDirectory.of(tempDir.resolve("新 数据"));

        DataDirectoryMover.DataDirectoryMoveResult result =
                new DataDirectoryMover(bootstrap).switchTo(current, target);

        assertThat(result.filesCopied()).isEqualTo(4);
        assertThat(result.bytesCopied()).isPositive();
        assertThat(bootstrap.readDataDir()).contains(target.root());
        assertThat(target.databaseFile()).hasContent("sqlite-content");
        assertThat(target.filesDir().resolve("笔记 一.md")).hasContent("内容一");
        assertThat(target.filesDir().resolve("子目录").resolve("笔记二.txt")).hasContent("content-two");
        assertThat(target.logsDir().resolve("app.log")).hasContent("log-line");
        // 旧数据不动
        assertThat(current.databaseFile()).exists();
        assertThat(current.filesDir().resolve("笔记 一.md")).exists();
    }

    @Test
    @DisplayName("源目录为空时只创建结构并切换")
    void emptySourceStillSwitches(@TempDir Path tempDir) {
        BootstrapConfigStore bootstrap = new BootstrapConfigStore(tempDir.resolve(".a1ex"));
        DataDirectory current = DataDirectory.of(tempDir.resolve("空目录"));
        DataDirectory target = DataDirectory.of(tempDir.resolve("新目录"));

        DataDirectoryMover.DataDirectoryMoveResult result =
                new DataDirectoryMover(bootstrap).switchTo(current, target);

        assertThat(result.filesCopied()).isZero();
        assertThat(bootstrap.readDataDir()).contains(target.root());
        assertThat(target.root()).isDirectory();
    }

    @Test
    @DisplayName("同一个目录直接拒绝")
    void rejectsSameDirectory(@TempDir Path tempDir) throws Exception {
        BootstrapConfigStore bootstrap = new BootstrapConfigStore(tempDir.resolve(".a1ex"));
        DataDirectory current = seededDataDirectory(tempDir.resolve("数据"));

        assertThatThrownBy(() -> new DataDirectoryMover(bootstrap).switchTo(current, current))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("相同");
    }

    @Test
    @DisplayName("新目录是当前目录的下级时拒绝，避免递归复制")
    void rejectsNestedDirectory(@TempDir Path tempDir) throws Exception {
        BootstrapConfigStore bootstrap = new BootstrapConfigStore(tempDir.resolve(".a1ex"));
        DataDirectory current = seededDataDirectory(tempDir.resolve("数据"));
        DataDirectory nested = DataDirectory.of(current.root().resolve("更里面"));

        assertThatThrownBy(() -> new DataDirectoryMover(bootstrap).switchTo(current, nested))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("上级或下级");
    }

    @Test
    @DisplayName("大小写不同的同一目录也要拒绝（Windows 上最容易被漏判的情况）")
    void rejectsNestedDirectoryWithDifferentCase(@TempDir Path tempDir) throws Exception {
        BootstrapConfigStore bootstrap = new BootstrapConfigStore(tempDir.resolve(".a1ex"));
        DataDirectory current = seededDataDirectory(tempDir.resolve("Data"));
        Path differentlyCased = tempDir.resolve("DATA").resolve("deeper");
        DataDirectory nested = DataDirectory.of(differentlyCased);

        assertThatThrownBy(() -> new DataDirectoryMover(bootstrap).switchTo(current, nested))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("上级或下级");
    }

    @Test
    @DisplayName("上级目录同样拒绝：不能把数据搬进自己所在的目录")
    void rejectsParentDirectory(@TempDir Path tempDir) throws Exception {
        BootstrapConfigStore bootstrap = new BootstrapConfigStore(tempDir.resolve(".a1ex"));
        DataDirectory current = seededDataDirectory(tempDir.resolve("父级").resolve("数据"));
        DataDirectory parent = DataDirectory.of(current.root().getParent());

        assertThatThrownBy(() -> new DataDirectoryMover(bootstrap).switchTo(current, parent))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("上级或下级");
    }

    @Test
    @DisplayName("目标目录已有 agent.db 时拒绝，避免覆盖")
    void rejectsTargetWithExistingDatabase(@TempDir Path tempDir) throws Exception {
        BootstrapConfigStore bootstrap = new BootstrapConfigStore(tempDir.resolve(".a1ex"));
        DataDirectory current = seededDataDirectory(tempDir.resolve("数据"));
        DataDirectory target = seededDataDirectory(tempDir.resolve("另一个数据目录"));

        assertThatThrownBy(() -> new DataDirectoryMover(bootstrap).switchTo(current, target))
                .isInstanceOf(DataDirectoryException.class)
                .hasMessageContaining("agent.db");
        assertThat(bootstrap.readDataDir()).isEmpty();
    }
}
