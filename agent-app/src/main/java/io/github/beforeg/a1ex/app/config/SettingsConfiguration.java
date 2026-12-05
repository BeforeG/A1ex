package io.github.beforeg.a1ex.app.config;

import io.github.beforeg.a1ex.app.settings.SettingsService;
import io.github.beforeg.a1ex.infra.config.BootstrapConfigStore;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import io.github.beforeg.a1ex.infra.config.DataDirectoryMover;
import io.github.beforeg.a1ex.infra.config.WorkspaceValidator;
import io.github.beforeg.a1ex.infra.model.ModelConnectionTester;
import io.github.beforeg.a1ex.infra.security.ApiKeyStore;
import io.github.beforeg.a1ex.infra.settings.KnowledgeSettings;
import io.github.beforeg.a1ex.infra.settings.MemorySettings;
import io.github.beforeg.a1ex.infra.settings.SettingsRepository;
import io.github.beforeg.a1ex.infra.settings.WorkspaceStore;
import java.nio.file.Path;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 设置相关的 Bean 装配。 */
@Configuration(proxyBeanMethods = false)
public class SettingsConfiguration {

    @Bean
    public SettingsRepository settingsRepository(DataSource dataSource) {
        return new SettingsRepository(dataSource);
    }

    @Bean
    public KnowledgeSettings knowledgeSettings(SettingsRepository settingsRepository) {
        return new KnowledgeSettings(settingsRepository);
    }

    @Bean
    public MemorySettings memorySettings(SettingsRepository settingsRepository) {
        return new MemorySettings(settingsRepository);
    }

    @Bean
    public ApiKeyStore apiKeyStore(
            Path a1exConfigDir,
            io.github.beforeg.a1ex.infra.db.UserDatabaseRegistry userDatabaseRegistry) {
        return new ApiKeyStore(a1exConfigDir, userDatabaseRegistry);
    }

    @Bean
    public WorkspaceStore workspaceStore(SettingsRepository settingsRepository) {
        return new WorkspaceStore(settingsRepository);
    }

    @Bean
    public WorkspaceValidator workspaceValidator(Path a1exConfigDir, DataDirectory dataDirectory) {
        return new WorkspaceValidator(a1exConfigDir, dataDirectory);
    }

    @Bean
    public ModelConnectionTester modelConnectionTester() {
        return new ModelConnectionTester();
    }

    @Bean
    public SettingsService settingsService(
            Path a1exConfigDir,
            DataDirectory dataDirectory,
            SettingsRepository settingsRepository,
            ApiKeyStore apiKeyStore,
            WorkspaceStore workspaceStore,
            WorkspaceValidator workspaceValidator,
            DataDirectoryMover dataDirectoryMover,
            BootstrapConfigStore bootstrapConfigStore,
            ModelConnectionTester modelConnectionTester) {
        return new SettingsService(
                a1exConfigDir,
                dataDirectory,
                settingsRepository,
                apiKeyStore,
                workspaceStore,
                workspaceValidator,
                dataDirectoryMover,
                bootstrapConfigStore,
                modelConnectionTester);
    }
}
