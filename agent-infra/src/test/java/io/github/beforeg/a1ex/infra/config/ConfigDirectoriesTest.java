package io.github.beforeg.a1ex.infra.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("配置目录与云同步目录判定")
class ConfigDirectoriesTest {

    @Test
    @DisplayName("默认配置目录是 <userHome>/.a1ex")
    void defaultConfigDirIsUnderUserHome() {
        Path home = Path.of("C:\\Users\\someone");

        assertThat(ConfigDirectories.defaultConfigDir(home))
                .isEqualTo(home.resolve(".a1ex").toAbsolutePath().normalize());
    }

    @Test
    @DisplayName("默认数据目录是 <configDir>/data")
    void defaultDataDirIsInsideConfigDir() {
        Path configDir = Path.of("C:\\Users\\someone\\.a1ex");

        assertThat(ConfigDirectories.defaultDataDir(configDir))
                .isEqualTo(configDir.resolve("data").toAbsolutePath().normalize());
    }

    @Test
    @DisplayName("识别 OneDrive 目录")
    void detectsOneDrive() {
        assertThat(
                        ConfigDirectories.isUnderCloudSyncFolder(
                                Path.of("C:\\Users\\a\\OneDrive\\A1ex")))
                .isTrue();
        assertThat(
                        ConfigDirectories.isUnderCloudSyncFolder(
                                Path.of("C:\\Users\\a\\OneDrive - Contoso\\A1ex")))
                .isTrue();
    }

    @Test
    @DisplayName("识别中文网盘目录名")
    void detectsChineseSyncFolder() {
        assertThat(ConfigDirectories.isUnderCloudSyncFolder(Path.of("D:\\坚果云\\A1ex"))).isTrue();
        assertThat(ConfigDirectories.isUnderCloudSyncFolder(Path.of("D:\\百度网盘\\A1ex"))).isTrue();
    }

    @Test
    @DisplayName("普通目录不算云同步")
    void plainDirectoryIsNotCloudSynced() {
        assertThat(ConfigDirectories.isUnderCloudSyncFolder(Path.of("C:\\Users\\a\\A1ex")))
                .isFalse();
    }
}
