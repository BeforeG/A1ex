package io.github.beforeg.a1ex.infra.config;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * 决定用哪个数据目录。
 *
 * <p>优先级：启动参数 {@code --data-dir} &gt; {@code bootstrap.json} &gt; 默认 {@code
 * %USERPROFILE%\.a1ex\data}。相对路径按当前工作目录解析。
 */
public final class DataDirectoryResolver {

    private final Path configDir;
    private final BootstrapConfigStore bootstrap;

    public DataDirectoryResolver(Path configDir) {
        this(configDir, new BootstrapConfigStore(configDir));
    }

    public DataDirectoryResolver(Path configDir, BootstrapConfigStore bootstrap) {
        this.configDir =
                Objects.requireNonNull(configDir, "configDir").toAbsolutePath().normalize();
        this.bootstrap = Objects.requireNonNull(bootstrap, "bootstrap");
    }

    public Path configDir() {
        return configDir;
    }

    /**
     * 按优先级解析数据目录。
     *
     * @param commandLineDataDir 启动参数 {@code --data-dir} 的值，没有传就传 {@link Optional#empty()}
     * @return 数据目录与它的来源
     * @throws DataDirectoryException 路径非法，或 bootstrap.json 内容无法解析
     */
    public ResolvedDataDirectory resolve(Optional<String> commandLineDataDir) {
        Objects.requireNonNull(commandLineDataDir, "commandLineDataDir");
        Optional<String> fromCommandLine = commandLineDataDir.filter(value -> !value.isBlank());
        if (fromCommandLine.isPresent()) {
            return new ResolvedDataDirectory(
                    toAbsolutePath(fromCommandLine.get(), "启动参数 --data-dir"),
                    DataDirectorySource.COMMAND_LINE);
        }
        Optional<Path> fromBootstrap = bootstrap.readDataDir();
        if (fromBootstrap.isPresent()) {
            return new ResolvedDataDirectory(
                    fromBootstrap.get(), DataDirectorySource.BOOTSTRAP_FILE);
        }
        return new ResolvedDataDirectory(
                ConfigDirectories.defaultDataDir(configDir), DataDirectorySource.DEFAULT);
    }

    private static Path toAbsolutePath(String rawPath, String origin) {
        try {
            return Path.of(rawPath).toAbsolutePath().normalize();
        } catch (InvalidPathException e) {
            throw new DataDirectoryException(origin + " 指定的数据目录不是合法路径：" + rawPath, e);
        }
    }
}
