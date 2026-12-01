package io.github.beforeg.a1ex.infra.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("数据目录解析优先级")
class DataDirectoryResolverTest {

    @Test
    @DisplayName("什么都没配时用默认目录")
    void fallsBackToDefault(@TempDir Path tempDir) {
        Path configDir = tempDir.resolve(".a1ex");
        DataDirectoryResolver resolver = new DataDirectoryResolver(configDir);

        ResolvedDataDirectory resolved = resolver.resolve(Optional.empty());

        assertThat(resolved.source()).isEqualTo(DataDirectorySource.DEFAULT);
        assertThat(resolved.path()).isEqualTo(ConfigDirectories.defaultDataDir(configDir));
    }

    @Test
    @DisplayName("bootstrap.json 优先于默认目录")
    void bootstrapFileWinsOverDefault(@TempDir Path tempDir) {
        Path configDir = tempDir.resolve(".a1ex");
        Path custom = tempDir.resolve("D 盘 数据");
        new BootstrapConfigStore(configDir).writeDataDir(custom);

        ResolvedDataDirectory resolved =
                new DataDirectoryResolver(configDir).resolve(Optional.empty());

        assertThat(resolved.source()).isEqualTo(DataDirectorySource.BOOTSTRAP_FILE);
        assertThat(resolved.path()).isEqualTo(custom.toAbsolutePath().normalize());
    }

    @Test
    @DisplayName("启动参数优先于 bootstrap.json")
    void commandLineWinsOverBootstrap(@TempDir Path tempDir) {
        Path configDir = tempDir.resolve(".a1ex");
        new BootstrapConfigStore(configDir).writeDataDir(tempDir.resolve("from-bootstrap"));
        Path fromCommandLine = tempDir.resolve("from-argument");

        ResolvedDataDirectory resolved =
                new DataDirectoryResolver(configDir)
                        .resolve(Optional.of(fromCommandLine.toString()));

        assertThat(resolved.source()).isEqualTo(DataDirectorySource.COMMAND_LINE);
        assertThat(resolved.path()).isEqualTo(fromCommandLine.toAbsolutePath().normalize());
    }

    @Test
    @DisplayName("空白启动参数按没传处理")
    void blankCommandLineIsIgnored(@TempDir Path tempDir) {
        Path configDir = tempDir.resolve(".a1ex");

        ResolvedDataDirectory resolved =
                new DataDirectoryResolver(configDir).resolve(Optional.of("   "));

        assertThat(resolved.source()).isEqualTo(DataDirectorySource.DEFAULT);
    }

    @Test
    @DisplayName("相对路径按当前工作目录解析")
    void relativePathIsResolvedAgainstWorkingDirectory(@TempDir Path tempDir) {
        Path configDir = tempDir.resolve(".a1ex");

        ResolvedDataDirectory resolved =
                new DataDirectoryResolver(configDir).resolve(Optional.of("相对目录 带空格"));

        assertThat(resolved.path()).isEqualTo(Path.of("相对目录 带空格").toAbsolutePath().normalize());
        assertThat(resolved.path().isAbsolute()).isTrue();
    }

    @Test
    @DisplayName("非法路径给出可读错误")
    void invalidPathFails(@TempDir Path tempDir) {
        DataDirectoryResolver resolver = new DataDirectoryResolver(tempDir.resolve(".a1ex"));

        assertThatThrownBy(() -> resolver.resolve(Optional.of("bad\u0000path")))
                .isInstanceOf(DataDirectoryException.class)
                .hasMessageContaining("--data-dir");
    }
}
