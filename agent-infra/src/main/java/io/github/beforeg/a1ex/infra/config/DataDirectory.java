package io.github.beforeg.a1ex.infra.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * 数据目录的约定：一个目录里固定放数据库、附件、日志和备份。
 *
 * <pre>
 * &lt;data-dir&gt;/
 * ├─ agent.db     SQLite 数据库
 * ├─ files/       用户上传的文件
 * ├─ logs/        应用日志
 * └─ backups/     导出与备份
 * </pre>
 *
 * @param root 数据目录的绝对路径
 */
public record DataDirectory(Path root) {

    public static final String DATABASE_FILE_NAME = "agent.db";
    public static final String FILES_DIR_NAME = "files";
    public static final String LOGS_DIR_NAME = "logs";
    public static final String BACKUPS_DIR_NAME = "backups";
    public static final String TRASH_DIR_NAME = "trash";

    public DataDirectory {
        root = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
    }

    public static DataDirectory of(Path root) {
        return new DataDirectory(root);
    }

    /** SQLite 数据库文件。 */
    public Path databaseFile() {
        return root.resolve(DATABASE_FILE_NAME);
    }

    /** 用户文件目录。 */
    public Path filesDir() {
        return root.resolve(FILES_DIR_NAME);
    }

    /** 日志目录。 */
    public Path logsDir() {
        return root.resolve(LOGS_DIR_NAME);
    }

    /** 备份目录。 */
    public Path backupsDir() {
        return root.resolve(BACKUPS_DIR_NAME);
    }

    /** 回收目录：删除文件时移到这里，用户可恢复（首次删除时才创建）。 */
    public Path trashDir() {
        return root.resolve(TRASH_DIR_NAME);
    }

    /** 是否落在云同步目录里（只用于提示）。 */
    public boolean isUnderCloudSyncFolder() {
        return ConfigDirectories.isUnderCloudSyncFolder(root);
    }

    /**
     * 创建子目录并确认真的能写。
     *
     * <p>不只看 {@code Files.isWritable}：Windows 上它对 ACL 与父目录权限的判断并不可靠，所以实际写一个探针文件。
     *
     * @throws DataDirectoryException 路径被文件占用、无权限或磁盘不可写
     */
    public void ensureUsable() {
        if (Files.exists(root) && !Files.isDirectory(root)) {
            throw new DataDirectoryException("数据目录位置被一个文件占用：" + root);
        }
        for (Path dir : subDirectories()) {
            try {
                Files.createDirectories(dir);
            } catch (IOException e) {
                throw new DataDirectoryException(
                        "无法创建数据目录：" + dir + "（" + e.getMessage() + "）。请换一个可写的位置，并检查是否被其他程序占用。", e);
            }
            probeWritable(dir);
        }
    }

    /** 需要存在的子目录，按创建顺序返回。 */
    public List<Path> subDirectories() {
        return List.of(root, filesDir(), logsDir(), backupsDir());
    }

    private static void probeWritable(Path dir) {
        Path probe = dir.resolve(".a1ex-write-test");
        try {
            Files.writeString(probe, "ok", StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DataDirectoryException(
                    "数据目录不可写：" + dir + "（" + e.getMessage() + "）。可能没有权限，或位于不允许写入的位置。", e);
        } finally {
            try {
                Files.deleteIfExists(probe);
            } catch (IOException ignored) {
                // 探针文件删不掉不影响可用性判断，退出时会被清理工具处理
            }
        }
    }
}
