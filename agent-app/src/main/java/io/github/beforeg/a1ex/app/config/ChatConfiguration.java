package io.github.beforeg.a1ex.app.config;

import io.github.beforeg.a1ex.app.chat.ChatService;
import io.github.beforeg.a1ex.app.chat.KnowledgeRetriever;
import io.github.beforeg.a1ex.app.chat.ModelSettingsResolver;
import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.app.image.ImageStore;
import io.github.beforeg.a1ex.app.memory.MemoryExtractionService;
import io.github.beforeg.a1ex.app.memory.MemoryProfileService;
import io.github.beforeg.a1ex.app.plan.PlanApprovalService;
import io.github.beforeg.a1ex.app.plan.PlanService;
import io.github.beforeg.a1ex.app.tool.ToolApprovalService;
import io.github.beforeg.a1ex.core.model.ModelProvider;
import io.github.beforeg.a1ex.core.tool.PermissionPolicy;
import io.github.beforeg.a1ex.core.tool.ToolRegistry;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import io.github.beforeg.a1ex.infra.conversation.MessageRepository;
import io.github.beforeg.a1ex.infra.image.MessageImageRepository;
import io.github.beforeg.a1ex.infra.knowledge.KnowledgeIndex;
import io.github.beforeg.a1ex.infra.knowledge.TextEmbedder;
import io.github.beforeg.a1ex.infra.model.DeepSeekModelProvider;
import io.github.beforeg.a1ex.infra.plan.PlanRepository;
import io.github.beforeg.a1ex.infra.security.ApiKeyStore;
import io.github.beforeg.a1ex.infra.settings.KnowledgeSettings;
import io.github.beforeg.a1ex.infra.settings.SettingsRepository;
import io.github.beforeg.a1ex.infra.settings.WorkspaceStore;
import io.github.beforeg.a1ex.infra.tool.CurrentTimeTool;
import io.github.beforeg.a1ex.infra.tool.DeleteFileTool;
import io.github.beforeg.a1ex.infra.tool.ListFilesTool;
import io.github.beforeg.a1ex.infra.tool.ReadFileTool;
import io.github.beforeg.a1ex.infra.tool.SearchFilesTool;
import io.github.beforeg.a1ex.infra.tool.ToolAuditRepository;
import io.github.beforeg.a1ex.infra.tool.WebFetchTool;
import io.github.beforeg.a1ex.infra.tool.WriteFileTool;
import io.github.beforeg.a1ex.infra.web.WebFetchService;
import io.github.beforeg.a1ex.infra.workspace.WorkspaceFileService;
import io.github.beforeg.a1ex.infra.workspace.WorkspacePathGuard;
import java.nio.file.Path;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 聊天相关 Bean。 */
@Configuration(proxyBeanMethods = false)
public class ChatConfiguration {

    @Bean
    public ModelProvider modelProvider() {
        return new DeepSeekModelProvider();
    }

    @Bean
    public ModelSettingsResolver modelSettingsResolver(
            SettingsRepository settingsRepository,
            ApiKeyStore apiKeyStore,
            ModelProvider modelProvider) {
        return new ModelSettingsResolver(settingsRepository, apiKeyStore, modelProvider);
    }

    @Bean
    public WorkspacePathGuard workspacePathGuard(
            WorkspaceStore workspaceStore, Path a1exConfigDir, DataDirectory dataDirectory) {
        return new WorkspacePathGuard(workspaceStore::list, a1exConfigDir, dataDirectory);
    }

    @Bean
    public WorkspaceFileService workspaceFileService(
            WorkspacePathGuard workspacePathGuard, DataDirectory dataDirectory) {
        return new WorkspaceFileService(workspacePathGuard, dataDirectory);
    }

    @Bean
    public ToolRegistry toolRegistry(WorkspaceFileService workspaceFileService) {
        return new ToolRegistry(
                List.of(
                        new CurrentTimeTool(),
                        new ListFilesTool(workspaceFileService),
                        new ReadFileTool(workspaceFileService),
                        new SearchFilesTool(workspaceFileService),
                        new WriteFileTool(workspaceFileService),
                        new DeleteFileTool(workspaceFileService),
                        new WebFetchTool(WebFetchService.standard())));
    }

    /** 读操作直接放行，写与删除要用户确认。 */
    @Bean
    public PermissionPolicy permissionPolicy() {
        return new PermissionPolicy();
    }

    @Bean
    public ToolAuditRepository toolAuditRepository(DataSource dataSource) {
        return new ToolAuditRepository(dataSource);
    }

    /** 知识库检索：问题向量在内存索引里找资料，注入到对话的系统提示里。 */
    @Bean
    public KnowledgeRetriever knowledgeRetriever(
            KnowledgeIndex knowledgeIndex, ObjectProvider<TextEmbedder> textEmbedder) {
        return new KnowledgeRetriever(knowledgeIndex, textEmbedder::getObject);
    }

    @Bean
    public ChatService chatService(
            ConversationService conversationService,
            MessageRepository messageRepository,
            ModelSettingsResolver modelSettingsResolver,
            ToolRegistry toolRegistry,
            PermissionPolicy permissionPolicy,
            ToolApprovalService toolApprovalService,
            ToolAuditRepository toolAuditRepository,
            KnowledgeRetriever knowledgeRetriever,
            KnowledgeSettings knowledgeSettings,
            MemoryExtractionService memoryExtraction,
            MemoryProfileService memoryProfile,
            PlanService planService,
            PlanApprovalService planApprovals,
            PlanRepository planRepository,
            ImageStore imageStore,
            MessageImageRepository messageImages) {
        return new ChatService(
                conversationService,
                messageRepository,
                modelSettingsResolver,
                toolRegistry,
                permissionPolicy,
                toolApprovalService,
                toolAuditRepository,
                knowledgeRetriever,
                knowledgeSettings,
                memoryExtraction,
                memoryProfile,
                planService,
                planApprovals,
                planRepository,
                imageStore,
                messageImages);
    }
}
