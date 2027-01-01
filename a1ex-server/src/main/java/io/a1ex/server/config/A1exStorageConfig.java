package io.a1ex.server.config;

import io.a1ex.storage.*;
import io.a1ex.storage.repo.*;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import java.nio.file.Path;

@Configuration(proxyBeanMethods = false)
public class A1exStorageConfig {
    private SqliteDatabase database;

    @Bean
    DataDirectoryLayout dataDirectoryLayout(@Value("${a1ex.data-dir}") Path root) {
        return new DataDirectoryLayout(root);
    }

    @Bean
    ProviderCredentials providerCredentials(SecretVault vault, ProviderRepository providers) {
        return new ProviderCredentials(vault, providers);
    }

    @Bean
    SecretVault secretVault(DataDirectoryLayout paths) {
        return new SecretVault(paths);
    }

    @Bean(destroyMethod = "")
    SqliteDatabase sqliteDatabase(DataDirectoryLayout paths) {
        database = new SqliteDatabase(paths);
        return database;
    }

    @PreDestroy
    void shutdown() {
        if (database != null) database.close();
    }

    @Bean(initMethod = "migrate")
    SchemaMigrator schemaMigrator(SqliteDatabase db) {
        return new SchemaMigrator(db);
    }

    @Bean(initMethod = "seed")
    @DependsOn("schemaMigrator")
    DefaultDataSeeder defaultDataSeeder(SqliteDatabase db, ProviderRepository providers, PersonaRepository personas) {
        return new DefaultDataSeeder(db, providers, personas);
    }

    @Bean
    ProviderRepository providerRepository(SqliteDatabase db) {
        return new ProviderRepository(db);
    }

    @Bean
    WorkspaceRepository workspaceRepository(SqliteDatabase db) {
        return new WorkspaceRepository(db);
    }

    @Bean
    ConversationRepository conversationRepository(SqliteDatabase db) {
        return new ConversationRepository(db);
    }

    @Bean
    MessageRepository messageRepository(SqliteDatabase db) {
        return new MessageRepository(db);
    }

    @Bean
    ToolApprovalRepository toolApprovalRepository(SqliteDatabase db) {
        return new ToolApprovalRepository(db);
    }

    @Bean
    AuditLogRepository auditLogRepository(SqliteDatabase db) {
        return new AuditLogRepository(db);
    }

    @Bean
    PersonaRepository personaRepository(SqliteDatabase db) {
        return new PersonaRepository(db);
    }

    @Bean
    MemoryRepository memoryRepository(SqliteDatabase db) {
        return new MemoryRepository(db);
    }

    @Bean
    UserProfileRepository userProfileRepository(SqliteDatabase db) {
        return new UserProfileRepository(db);
    }

    @Bean
    RagRepository ragRepository(SqliteDatabase db) {
        return new RagRepository(db);
    }

    @Bean
    McpServerRepository mcpServerRepository(SqliteDatabase db) {
        return new McpServerRepository(db);
    }

    @Bean
    CliToolRepository cliToolRepository(SqliteDatabase db) {
        return new CliToolRepository(db);
    }

    @Bean
    ScheduledTaskRepository scheduledTaskRepository(SqliteDatabase db) {
        return new ScheduledTaskRepository(db);
    }

    @Bean
    BriefingRepository briefingRepository(SqliteDatabase db) {
        return new BriefingRepository(db);
    }

    @Bean
    AlarmRepository alarmRepository(SqliteDatabase db) {
        return new AlarmRepository(db);
    }

    @Bean
    PlanRepository planRepository(SqliteDatabase db) {
        return new PlanRepository(db);
    }

    @Bean
    PriceWatchRepository priceWatchRepository(SqliteDatabase db) {
        return new PriceWatchRepository(db);
    }

    @Bean
    EmailRepository emailRepository(SqliteDatabase db) {
        return new EmailRepository(db);
    }

    @Bean
    UsageStatRepository usageStatRepository(SqliteDatabase db) {
        return new UsageStatRepository(db);
    }
}
