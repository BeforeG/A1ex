package io.github.beforeg.a1ex.app.config;

import io.github.beforeg.a1ex.app.chat.ChatService;
import io.github.beforeg.a1ex.app.chat.ModelSettingsResolver;
import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.app.tool.ToolApprovalService;
import io.github.beforeg.a1ex.core.model.ModelProvider;
import io.github.beforeg.a1ex.core.tool.PermissionPolicy;
import io.github.beforeg.a1ex.core.tool.ToolRegistry;
import io.github.beforeg.a1ex.infra.conversation.MessageRepository;
import io.github.beforeg.a1ex.infra.model.DeepSeekModelProvider;
import io.github.beforeg.a1ex.infra.security.ApiKeyStore;
import io.github.beforeg.a1ex.infra.settings.SettingsRepository;
import io.github.beforeg.a1ex.infra.tool.CurrentTimeTool;
import io.github.beforeg.a1ex.infra.tool.ToolAuditRepository;
import java.util.List;
import javax.sql.DataSource;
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
    public ToolRegistry toolRegistry() {
        return new ToolRegistry(List.of(new CurrentTimeTool()));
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

    @Bean
    public ChatService chatService(
            ConversationService conversationService,
            MessageRepository messageRepository,
            ModelSettingsResolver modelSettingsResolver,
            ToolRegistry toolRegistry,
            PermissionPolicy permissionPolicy,
            ToolApprovalService toolApprovalService,
            ToolAuditRepository toolAuditRepository) {
        return new ChatService(
                conversationService,
                messageRepository,
                modelSettingsResolver,
                toolRegistry,
                permissionPolicy,
                toolApprovalService,
                toolAuditRepository);
    }
}
