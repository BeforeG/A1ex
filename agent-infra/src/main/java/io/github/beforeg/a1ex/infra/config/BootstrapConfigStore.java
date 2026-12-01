package io.github.beforeg.a1ex.infra.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Optional;

/**
 * 读写配置目录里的 {@code bootstrap.json}。
 *
 * <p>文件内容只有一件事：数据目录在哪。写成
 *
 * <pre>{@code { "version": 1, "dataDir": "D:\\A1ex 数据" } }</pre>
 *
 * <p>路径以字符串原样保存，Windows 的反斜杠由 Jackson 转义，中文与空格都不需要额外处理。
 */
public final class BootstrapConfigStore {

    /** 当前文件格式版本，以后改结构时用来做迁移判断。 */
    public static final int CURRENT_VERSION = 1;

    private final Path configDir;
    private final ObjectMapper mapper;

    public BootstrapConfigStore(Path configDir) {
        this.configDir =
                Objects.requireNonNull(configDir, "configDir").toAbsolutePath().normalize();
        this.mapper =
                new ObjectMapper()
                        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                        .enable(SerializationFeature.INDENT_OUTPUT);
    }

    /** bootstrap.json 的完整路径。 */
    public Path file() {
        return configDir.resolve(ConfigDirectories.BOOTSTRAP_FILE_NAME);
    }

    /**
     * 读取配置的数据目录。
     *
     * @return 配置存在且非空时返回该路径；文件不存在、字段为空时返回 {@link Optional#empty()}
     * @throws DataDirectoryException 文件内容不是合法 JSON，或路径无法解析
     */
    public Optional<Path> readDataDir() {
        Path file = file();
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        BootstrapFile config;
        try {
            config =
                    mapper.readValue(
                            Files.readString(file, StandardCharsets.UTF_8), BootstrapFile.class);
        } catch (IOException e) {
            throw new DataDirectoryException(
                    "bootstrap.json 内容无法解析：" + file + "（" + e.getMessage() + "）", e);
        }
        if (config == null || config.dataDir() == null || config.dataDir().isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Path.of(config.dataDir()));
        } catch (RuntimeException e) {
            throw new DataDirectoryException("bootstrap.json 里的数据目录不是合法路径：" + config.dataDir(), e);
        }
    }

    /**
     * 把数据目录写进 bootstrap.json。
     *
     * <p>先写临时文件再原子替换，避免写到一半掉电导致文件损坏。
     *
     * @param dataDir 新的数据目录
     */
    public void writeDataDir(Path dataDir) {
        Objects.requireNonNull(dataDir, "dataDir");
        Path file = file();
        try {
            Files.createDirectories(configDir);
            String json =
                    mapper.writeValueAsString(
                            new BootstrapFile(
                                    CURRENT_VERSION,
                                    dataDir.toAbsolutePath().normalize().toString()));
            Path temp = configDir.resolve(ConfigDirectories.BOOTSTRAP_FILE_NAME + ".tmp");
            Files.writeString(temp, json, StandardCharsets.UTF_8);
            moveReplacing(temp, file);
        } catch (IOException e) {
            throw new DataDirectoryException(
                    "写入 bootstrap.json 失败：" + file + "（" + e.getMessage() + "）", e);
        }
    }

    private static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(
                    source,
                    target,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * bootstrap.json 的存储结构。
     *
     * @param version 格式版本
     * @param dataDir 数据目录的绝对路径
     */
    public record BootstrapFile(int version, String dataDir) {}
}
