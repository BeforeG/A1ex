package io.github.beforeg.a1ex.app.config;

import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.infra.conversation.ConversationRepository;
import io.github.beforeg.a1ex.infra.conversation.MessageRepository;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 会话相关 Bean。 */
@Configuration(proxyBeanMethods = false)
public class ConversationConfiguration {

    @Bean
    public ConversationRepository conversationRepository(DataSource dataSource) {
        return new ConversationRepository(dataSource);
    }

    @Bean
    public MessageRepository messageRepository(DataSource dataSource) {
        return new MessageRepository(dataSource);
    }

    @Bean
    public ConversationService conversationService(
            ConversationRepository conversationRepository, MessageRepository messageRepository) {
        return new ConversationService(conversationRepository, messageRepository);
    }
}
