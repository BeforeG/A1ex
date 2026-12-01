package io.github.beforeg.a1ex.app.config;

import io.github.beforeg.a1ex.app.chat.ChatService;
import io.github.beforeg.a1ex.app.chat.ModelSettingsResolver;
import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.core.model.ModelProvider;
import io.github.beforeg.a1ex.infra.conversation.MessageRepository;
import io.github.beforeg.a1ex.infra.model.DeepSeekModelProvider;
import io.github.beforeg.a1ex.infra.security.ApiKeyStore;
import io.github.beforeg.a1ex.infra.settings.SettingsRepository;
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
    public ChatService chatService(
            ConversationService conversationService,
            MessageRepository messageRepository,
            ModelSettingsResolver modelSettingsResolver) {
        return new ChatService(conversationService, messageRepository, modelSettingsResolver);
    }
}
