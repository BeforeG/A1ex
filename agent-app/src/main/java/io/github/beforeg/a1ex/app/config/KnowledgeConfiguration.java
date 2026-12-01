package io.github.beforeg.a1ex.app.config;

import io.github.beforeg.a1ex.infra.knowledge.DocumentRepository;
import io.github.beforeg.a1ex.infra.knowledge.DocumentTextParser;
import io.github.beforeg.a1ex.infra.knowledge.KnowledgeImportService;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 知识库相关的 Bean 装配。 */
@Configuration(proxyBeanMethods = false)
public class KnowledgeConfiguration {

    @Bean
    public DocumentRepository documentRepository(DataSource dataSource) {
        return new DocumentRepository(dataSource);
    }

    @Bean
    public DocumentTextParser documentTextParser() {
        return new DocumentTextParser();
    }

    @Bean
    public KnowledgeImportService knowledgeImportService(
            DocumentRepository documentRepository, DocumentTextParser documentTextParser) {
        return new KnowledgeImportService(documentRepository, documentTextParser);
    }
}
