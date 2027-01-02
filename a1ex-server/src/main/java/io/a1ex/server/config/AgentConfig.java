package io.a1ex.server.config;

import io.a1ex.agent.*;
import io.a1ex.llm.*;
import io.a1ex.storage.*;
import io.a1ex.storage.repo.*;
import io.a1ex.tools.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.*;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
public class AgentConfig {
    @Bean ModelProfileRegistry profiles() { return new ModelProfileRegistry(); }
    @Bean ToolPolicyEngine toolPolicyEngine() { return new ToolPolicyEngine(); }
    @Bean FileSnapshotManager fileSnapshotManager(DataDirectoryLayout paths, SqliteDatabase db) {
        return new FileSnapshotManager(paths, new FileSnapshotRepository(db));
    }

    @Bean @ConditionalOnMissingBean
    LlmClient llmClient(ProviderCredentials credentials) { return new LangChain4jLlmClient(credentials); }

    @Bean
    ProviderConnectionTester providerTester(ProviderCredentials credentials, ModelProfileRegistry profiles) {
        return new ProviderConnectionTester(credentials, profiles);
    }

    @Bean
    AdaptiveContextManager contexts(ConversationRepository chats, MessageRepository messages,
                                    ProviderRepository providers, PersonaRepository personas,
                                    WorkspaceRepository workspaces, ModelProfileRegistry profiles,
                                    LlmClient llm, DataDirectoryLayout paths) {
        return new AdaptiveContextManager(chats, messages, providers, personas, workspaces, profiles, llm, paths);
    }

    @Bean @DependsOn("schemaMigrator")
    ToolRegistry toolRegistry(SqliteDatabase db, CliToolRepository cli, FileSnapshotManager files,
                              LifeSecretaryService life, ProactiveSchedulerService scheduler) {
        var registry = new ToolRegistry(new ToolSettingsRepository(db));
        BuiltinTools.register(registry, files);
        LifeTools.register(registry, life);
        registry.register(new ScheduleTool(scheduler));
        cli.list().forEach(config -> registry.register(new CliToolAdapter(config)));
        return registry;
    }

    @Bean
    McpClientManager mcpClientManager(McpServerRepository servers, ToolRegistry registry, SecretVault vault) {
        return new McpClientManager(servers, registry, vault);
    }

    @Bean @DependsOn("schemaMigrator")
    ApprovalGate approvalGate(ToolApprovalRepository repo, NotificationBus bus,
                              @Value("${a1ex.approval-timeout:120s}") Duration timeout,
                              @Value("${a1ex.approval-heartbeat:10s}") Duration heartbeat) {
        return new ApprovalGate(repo, timeout, heartbeat, bus::publish);
    }

    @Bean
    AgentHarnessService agentHarnessService(SqliteDatabase db, AdaptiveContextManager ctx, LlmClient llm,
            ToolRegistry registry, ToolPolicyEngine policy, ApprovalGate gate, RagContextHook rag,
            MemoryContextHook memory, PostTurnMemoryHook post, @Value("${a1ex.max-steps:12}") int steps,
            @Value("${a1ex.max-tool-calls:24}") int maxCalls) {
        return new AgentHarnessService(db, ctx, llm, registry, policy, gate,
                new AgentHarnessService.Hooks(rag, memory, post), steps, maxCalls);
    }
}
