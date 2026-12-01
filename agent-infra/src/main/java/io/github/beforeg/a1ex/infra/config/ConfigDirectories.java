package io.github.beforeg.a1ex.infra.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * 配置目录与「云同步目录」判定。
 *
 * <p>配置目录固定为 {@code %USERPROFILE%\.a1ex}，里面放 {@code bootstrap.json} 和密钥文件；数据目录由用户选择，可能落在
 * 网盘同步目录里，发现时只提示、不阻止。
 */
public final class ConfigDirectories {

    /** 配置目录名，位于用户主目录下。 */
    public static final String CONFIG_DIR_NAME = ".a1ex";

    /** 数据目录的默认位置：{@code %USERPROFILE%\.a1ex\data}。 */
    public static final String DEFAULT_DATA_DIR_NAME = "data";

    /** bootstrap.json 的文件名。 */
    public static final String BOOTSTRAP_FILE_NAME = "bootstrap.json";

    private ConfigDirectories() {}

    /** 返回默认配置目录 {@code <userHome>/.a1ex}。 */
    public static Path defaultConfigDir(Path userHome) {
        return userHome.toAbsolutePath().normalize().resolve(CONFIG_DIR_NAME);
    }

    /** 返回默认数据目录 {@code <configDir>/data}。 */
    public static Path defaultDataDir(Path configDir) {
        return configDir.toAbsolutePath().normalize().resolve(DEFAULT_DATA_DIR_NAME);
    }

    /**
     * 粗略判断路径是否位于常见的云同步目录下。
     *
     * <p>只做提示用途：同步工具可能锁定数据库文件、造成冲突副本，所以界面上要提醒用户换个位置。
     *
     * @param path 待判断的绝对路径
     * @return 命中 OneDrive、Dropbox、Google Drive、iCloud、坚果云、百度网盘等目录名时为 {@code true}
     */
    public static boolean isUnderCloudSyncFolder(Path path) {
        Path absolute = path.toAbsolutePath().normalize();
        for (Path segment : absolute) {
            String name = segment.toString().toLowerCase(Locale.ROOT);
            if (CLOUD_SYNC_MARKERS.stream().anyMatch(name::contains)) {
                return true;
            }
        }
        return false;
    }

    private static final java.util.List<String> CLOUD_SYNC_MARKERS =
            java.util.List.of(
                    "onedrive",
                    "dropbox",
                    "google drive",
                    "google-drive",
                    "googledrive",
                    "icloud drive",
                    "icloud~",
                    "nutstore",
                    "坚果云",
                    "百度网盘",
                    "baidunetdisk",
                    "weiyun");

    /** 判断目录是否已经存在且是目录（不存在也算「可用」，调用方会创建）。 */
    static boolean isDirectoryOrMissing(Path path) {
        return !Files.exists(path) || Files.isDirectory(path);
    }
}
