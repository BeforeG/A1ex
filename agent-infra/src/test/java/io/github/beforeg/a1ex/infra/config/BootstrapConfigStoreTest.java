package io.github.beforeg.a1ex.infra.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("bootstrap.json 读写")
class BootstrapConfigStoreTest {

    @Test
    @DisplayName("写入后能读回，中文与空格路径保持原样")
    void roundTripsChinesePathWithSpaces(@TempDir Path tempDir) {
        BootstrapConfigStore store = new BootstrapConfigStore(tempDir.resolve(".a1ex"));
        Path dataDir = tempDir.resolve("我的 数据 目录").toAbsolutePath().normalize();

        store.writeDataDir(dataDir);

        assertThat(store.file()).exists();
        assertThat(store.readDataDir()).contains(dataDir);
    }

    @Test
    @DisplayName("文件不存在时返回空")
    void missingFileMeansEmpty(@TempDir Path tempDir) {
        BootstrapConfigStore store = new BootstrapConfigStore(tempDir.resolve("nothing"));

        assertThat(store.readDataDir()).isEmpty();
    }

    @Test
    @DisplayName("字段为空时返回空")
    void blankDataDirMeansEmpty(@TempDir Path tempDir) throws Exception {
        Path configDir = tempDir.resolve(".a1ex");
        Files.createDirectories(configDir);
        Files.writeString(
                configDir.resolve(ConfigDirectories.BOOTSTRAP_FILE_NAME),
                "{ \"version\": 1, \"dataDir\": \"  \" }",
                StandardCharsets.UTF_8);

        assertThat(new BootstrapConfigStore(configDir).readDataDir()).isEmpty();
    }

    @Test
    @DisplayName("内容不是合法 JSON 时报错并带上文件路径")
    void invalidJsonFails(@TempDir Path tempDir) throws Exception {
        Path configDir = tempDir.resolve(".a1ex");
        Files.createDirectories(configDir);
        Path file = configDir.resolve(ConfigDirectories.BOOTSTRAP_FILE_NAME);
        Files.writeString(file, "这不是 JSON", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> new BootstrapConfigStore(configDir).readDataDir())
                .isInstanceOf(DataDirectoryException.class)
                .hasMessageContaining("bootstrap.json")
                .hasMessageContaining(file.getFileName().toString());
    }

    @Test
    @DisplayName("忽略不认识的多余字段")
    void ignoresUnknownFields(@TempDir Path tempDir) throws Exception {
        Path configDir = tempDir.resolve(".a1ex");
        Files.createDirectories(configDir);
        Files.writeString(
                configDir.resolve(ConfigDirectories.BOOTSTRAP_FILE_NAME),
                "{ \"version\": 2, \"dataDir\": \"C:\\\\A1ex\", \"note\": \"以后加字段\" }",
                StandardCharsets.UTF_8);

        assertThat(new BootstrapConfigStore(configDir).readDataDir()).contains(Path.of("C:\\A1ex"));
    }

    @Test
    @DisplayName("写入失败时不留下半截文件")
    void writeIsAtomic(@TempDir Path tempDir) {
        BootstrapConfigStore store = new BootstrapConfigStore(tempDir.resolve(".a1ex"));
        Path first = tempDir.resolve("first").toAbsolutePath().normalize();
        store.writeDataDir(first);
        Path second = tempDir.resolve("second").toAbsolutePath().normalize();

        store.writeDataDir(second);

        assertThat(store.readDataDir()).contains(second);
        assertThat(tempDir.resolve(".a1ex").resolve(ConfigDirectories.BOOTSTRAP_FILE_NAME + ".tmp"))
                .doesNotExist();
    }
}
