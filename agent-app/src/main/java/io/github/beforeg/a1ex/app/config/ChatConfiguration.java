package io.github.beforeg.a1ex.app.config;

import io.github.beforeg.a1ex.app.chat.ChatService;
import io.github.beforeg.a1ex.app.chat.ModelSettingsResolver;
import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.core.model.ModelProvider;
import io.github.beforeg.a1ex.core.tool.ToolGate;
import io.github.beforeg.a1ex.core.tool.ToolRegistry;
import io.github.beforeg.a1ex.infra.conversation.MessageRepository;
import io.github.beforeg.a1ex.infra.model.DeepSeekModelProvider;
import io.github.beforeg.a1ex.infra.security.ApiKeyStore;
import io.github.beforeg.a1ex.infra.settings.SettingsRepository;
import io.github.beforeg.a1ex.infra.tool.CurrentTimeTool;
import java.util.List;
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

    /** M3-1 先用「全部放行」的闸门，M3-2 换成按风险等级确认的策略。 */
    @Bean
    public ToolGate toolGate() {
        return (tool, arguments, conversationId) -> ToolGate.GateDecision.allow();
    }

    @Bean
    public ChatService chatService(
            ConversationService conversationService,
            MessageRepository messageRepository,
            ModelSettingsResolver modelSettingsResolver,
            ToolRegistry toolRegistry,
            ToolGate toolGate) {
        return new ChatService(
                conversationService,
                messageRepository,
                modelSettingsResolver,
                toolRegistry,
                toolGate);
    }
}
