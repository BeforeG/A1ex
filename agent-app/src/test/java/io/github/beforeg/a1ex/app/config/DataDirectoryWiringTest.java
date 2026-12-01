package io.github.beforeg.a1ex.app.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.app.A1exApplication;
import io.github.beforeg.a1ex.infra.config.BootstrapConfigStore;
import io.github.beforeg.a1ex.infra.config.ConfigDirectories;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * 启动真实的应用上下文，验证数据目录优先级与目录落盘。
 *
 * <p>用 {@link SpringApplication} 而不是 {@code @SpringBootTest}，因为启动参数要在运行时按临时目录拼出来。
 */
@DisplayName("启动时的数据目录装配")
class DataDirectoryWiringTest {

    private static DataDirectory startAndGetDataDirectory(Path configDir, String... extraArgs) {
        String[] args = new String[extraArgs.length + 2];
        args[0] = "--server.port=0";
        args[1] = "--a1ex.config-dir=" + configDir;
        System.arraycopy(extraArgs, 0, args, 2, extraArgs.length);

        SpringApplication application = new SpringApplication(A1exApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        try (ConfigurableApplicationContext context = application.run(args)) {
            return context.getBean(DataDirectory.class);
        }
    }

    @Test
    @DisplayName("没有配置时用 <配置目录>/data 并创建结构")
    void usesDefaultDirectory(@TempDir Path tempDir) {
        Path configDir = tempDir.resolve(".a1ex");

        DataDirectory dataDirectory = startAndGetDataDirectory(configDir);

        assertThat(dataDirectory.root()).isEqualTo(ConfigDirectories.defaultDataDir(configDir));
        assertThat(dataDirectory.filesDir()).isDirectory();
        assertThat(dataDirectory.logsDir()).isDirectory();
        assertThat(dataDirectory.backupsDir()).isDirectory();
    }

    @Test
    @DisplayName("bootstrap.json 生效")
    void usesBootstrapFile(@TempDir Path tempDir) {
        Path configDir = tempDir.resolve(".a1ex");
        Path custom = tempDir.resolve("自定 义 目录");
        new BootstrapConfigStore(configDir).writeDataDir(custom);

        DataDirectory dataDirectory = startAndGetDataDirectory(configDir);

        assertThat(dataDirectory.root()).isEqualTo(custom.toAbsolutePath().normalize());
        assertThat(dataDirectory.root()).isDirectory();
    }

    @Test
    @DisplayName("--data-dir 覆盖 bootstrap.json")
    void commandLineOverridesBootstrap(@TempDir Path tempDir) throws Exception {
        Path configDir = tempDir.resolve(".a1ex");
        new BootstrapConfigStore(configDir).writeDataDir(tempDir.resolve("来自 bootstrap"));
        Path fromArgument = tempDir.resolve("来自 启动参数");

        DataDirectory dataDirectory =
                startAndGetDataDirectory(configDir, "--data-dir=" + fromArgument);

        assertThat(dataDirectory.root()).isEqualTo(fromArgument.toAbsolutePath().normalize());
        assertThat(dataDirectory.root()).isDirectory();
        // 只在内存里解析，不擅自改写 bootstrap.json
        assertThat(new BootstrapConfigStore(configDir).readDataDir())
                .contains(tempDir.resolve("来自 bootstrap").toAbsolutePath().normalize());
    }

    @Test
    @DisplayName("目录不可写时启动失败，错误信息里带路径")
    void failsFastWhenDirectoryIsNotUsable(@TempDir Path tempDir) throws Exception {
        Path configDir = tempDir.resolve(".a1ex");
        Path occupied = tempDir.resolve("被占用");
        Files.writeString(occupied, "this is a file");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> startAndGetDataDirectory(configDir, "--data-dir=" + occupied))
                .hasStackTraceContaining("被一个文件占用")
                .hasStackTraceContaining("被占用");
    }
}
