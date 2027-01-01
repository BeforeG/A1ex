package io.a1ex.server.config;

import io.a1ex.agent.*;
import io.a1ex.llm.*;
import io.a1ex.memory.*;
import io.a1ex.rag.*;
import io.a1ex.storage.*;
import io.a1ex.storage.repo.*;
import io.a1ex.tools.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.*;
import org.springframework.mail.javamail.*;
import java.time.*;

@Configuration(proxyBeanMethods = false)
public class AssistantConfig {
    @Bean
    EmbeddingProvider embeddingProvider(@Value("${a1ex.rag.embedding:bge}") String engine) {
        return switch (engine) {
            case "bge" -> new BgeLocalEmbeddingProvider();
            case "hashed" -> new HashedLexicalVectorProvider();
            default -> throw new IllegalArgumentException("Expected hashed or bge embedding engine");
        };
    }

    @Bean @DependsOn("schemaMigrator")
    HybridRagService rag(SqliteDatabase db, EmbeddingProvider provider) { return new HybridRagService(db, provider); }

    @Bean RagContextHook knowledgeHook(HybridRagService rag) { return new KnowledgeHook(rag); }

    @Bean
    IdentityFileManager identity(DataDirectoryLayout paths, WorkspaceRepository workspaces) {
        return new IdentityFileManager(paths, workspaces);
    }

    @Bean PersonaService personaService(SqliteDatabase db) { return new PersonaService(db); }
    @Bean MemoryService memoryService(MemoryRepository repo) { return new MemoryService(repo); }

    @Bean
    UserProfileService profile(UserProfileRepository traits, MemoryRepository memories,
                               ConversationRepository chats, IdentityFileManager files) {
        return new UserProfileService(traits, memories, chats, files);
    }

    @Bean
    MemoryAndPortraitHook memoryHook(MemoryService memories, UserProfileService profile) {
        return new MemoryAndPortraitHook(memories, profile);
    }

    @Bean PriceExtractor priceExtractor() { return new PriceExtractor(WebFetch::document); }
    @Bean LifeSecretaryService life(SqliteDatabase db) { return new LifeSecretaryService(db); }
    @Bean NotificationBus notifications() { return new NotificationBus(); }

    @Bean @ConditionalOnMissingBean
    MailTransport mailTransport() {
        return (config, password, draft) -> {
            var sender = new JavaMailSenderImpl();
            sender.setHost(config.host());
            sender.setPort(config.port());
            sender.setUsername(config.username());
            sender.setPassword(password);
            var properties = sender.getJavaMailProperties();
            properties.setProperty("mail.smtp.auth", Boolean.toString(!password.isEmpty()));
            boolean implicit = config.port() == 465;
            properties.setProperty("mail.smtp.ssl.enable", Boolean.toString(implicit));
            properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
            boolean startTls = !implicit && (config.startTls() || !password.isEmpty());
            properties.setProperty("mail.smtp.starttls.enable", Boolean.toString(startTls));
            properties.setProperty("mail.smtp.starttls.required", Boolean.toString(startTls));
            for (String key : new String[]{"connectiontimeout", "timeout", "writetimeout"}) {
                properties.setProperty("mail.smtp." + key, "10000");
            }
            var message = sender.createMimeMessage();
            var helper = new MimeMessageHelper(message, "UTF-8");
            helper.setValidateAddresses(true);
            helper.setFrom(config.fromAddress());
            helper.setTo(draft.toAddress());
            helper.setSubject(draft.subject());
            helper.setText(draft.bodyMarkdown(), false);
            sender.send(message);
        };
    }

    @Bean EmailDeliveryService delivery(SqliteDatabase db, SecretVault vault, MailTransport transport) {
        return new EmailDeliveryService(db, vault, transport);
    }

    @Bean
    BriefingComposer composer(LifeSecretaryService life, UserProfileService profile, HybridRagService rag,
                              ProviderRepository providers, ProviderCredentials credentials, LlmClient llm,
                              ModelProfileRegistry models) {
        return new BriefingComposer(life, profile, rag, providers, credentials, llm, models);
    }

    @Bean(initMethod = "start", destroyMethod = "close")
    @DependsOn("defaultDataSeeder")
    ProactiveSchedulerService scheduler(SqliteDatabase db, NotificationBus bus, BriefingComposer composer,
                                        @Value("${a1ex.scheduler.interval:15s}") Duration interval) {
        return new ProactiveSchedulerService(db, bus, composer, Clock.systemDefaultZone(), interval);
    }
}
