package io.github.beforeg.a1ex.app.config;

import io.github.beforeg.a1ex.infra.config.BootstrapConfigStore;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import io.github.beforeg.a1ex.infra.config.DataDirectoryMover;
import io.github.beforeg.a1ex.infra.config.DataDirectoryResolver;
import io.github.beforeg.a1ex.infra.config.ResolvedDataDirectory;
import java.nio.file.Path;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 启动时决定数据目录，并把配置读写与「更换目录」的能力暴露成 Bean。
 *
 * <p>解析顺序：{@code --data-dir} &gt; {@code bootstrap.json} &gt; {@code %USERPROFILE%\.a1ex\data}。
 * 目录不可写时直接启动失败并给出可读的原因，而不是等运行到一半才报错。
 */
@Configuration(proxyBeanMethods = false)
public class DataDirectoryConfiguration {

    private static final Logger log = LoggerFactory.getLogger(DataDirectoryConfiguration.class);

    /** 配置目录，默认 {@code %USERPROFILE%\.a1ex}；测试与便携模式可以覆盖。 */
    @Bean
    public Path a1exConfigDir(
            @Value("${a1ex.config-dir:${user.home}/.a1ex}") String configDirValue) {
        return Path.of(configDirValue).toAbsolutePath().normalize();
    }

    @Bean
    public BootstrapConfigStore bootstrapConfigStore(Path a1exConfigDir) {
        return new BootstrapConfigStore(a1exConfigDir);
    }

    @Bean
    public DataDirectoryMover dataDirectoryMover(BootstrapConfigStore bootstrapConfigStore) {
        return new DataDirectoryMover(bootstrapConfigStore);
    }

    @Bean
    public DataDirectory dataDirectory(
            Path a1exConfigDir,
            BootstrapConfigStore bootstrapConfigStore,
            ApplicationArguments arguments) {
        Optional<String> fromCommandLine = firstOption(arguments, "data-dir");
        ResolvedDataDirectory resolved =
                new DataDirectoryResolver(a1exConfigDir, bootstrapConfigStore)
                        .resolve(fromCommandLine);

        DataDirectory dataDirectory = DataDirectory.of(resolved.path());
        dataDirectory.ensureUsable();

        log.info("数据目录：{}（来源：{}）", dataDirectory.root(), resolved.source().description());
        if (dataDirectory.isUnderCloudSyncFolder()) {
            log.warn("数据目录位于云同步目录，同步工具可能锁定数据库或产生冲突副本，建议换到本地磁盘：{}", dataDirectory.root());
        }
        return dataDirectory;
    }

    private static Optional<String> firstOption(ApplicationArguments arguments, String name) {
        if (arguments == null || !arguments.containsOption(name)) {
            return Optional.empty();
        }
        return arguments.getOptionValues(name).stream().findFirst();
    }
}
