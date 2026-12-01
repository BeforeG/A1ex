package io.github.beforeg.a1ex.app.config;

import dev.langchain4j.model.embedding.onnx.bgesmallzhv15q.BgeSmallZhV15QuantizedEmbeddingModel;
import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.knowledge.DocumentRepository;
import io.github.beforeg.a1ex.infra.knowledge.DocumentTextParser;
import io.github.beforeg.a1ex.infra.knowledge.EmbeddingIndex;
import io.github.beforeg.a1ex.infra.knowledge.KnowledgeImportService;
import io.github.beforeg.a1ex.infra.knowledge.KnowledgeIndex;
import io.github.beforeg.a1ex.infra.knowledge.LocalTextEmbedder;
import io.github.beforeg.a1ex.infra.knowledge.TextEmbedder;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

/** 知识库相关的 Bean 装配：解析、嵌入、内存索引、导入服务。 */
@Configuration(proxyBeanMethods = false)
public class KnowledgeConfiguration {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeConfiguration.class);

    @Bean
    public DocumentRepository documentRepository(DataSource dataSource) {
        return new DocumentRepository(dataSource);
    }

    @Bean
    public DocumentTextParser documentTextParser() {
        return new DocumentTextParser();
    }

    /** 内存向量索引。数据本身在 SQLite 里，这里只是启动后重建的一份查询副本。 */
    @Bean
    public EmbeddingIndex embeddingIndex() {
        return new EmbeddingIndex();
    }

    /**
     * 知识库索引门面。创建时把库里已有的向量全部载入内存，所以先把迁移跑完（依赖 {@link DatabaseMigrator}）。
     *
     * <p>旧版本导入的切块没有向量，载入时会跳过；它们会出现在 {@code /api/knowledge/status} 的 {@code chunksWithoutEmbedding}
     * 里，删除后重新导入即可补上。
     */
    @Bean
    public KnowledgeIndex knowledgeIndex(
            DocumentRepository documentRepository,
            EmbeddingIndex embeddingIndex,
            DatabaseMigrator databaseMigrator) {
        KnowledgeIndex index = new KnowledgeIndex(documentRepository, embeddingIndex);
        int loaded = index.loadFromDatabase();
        log.info("知识库索引已载入 {} 个切块", loaded);
        return index;
    }

    /**
     * 本地嵌入模型，用进程内的 bge-small-zh-v1.5 量化模型，模型文件随 jar 发布，断网也能用。
     *
     * <p>标了 {@link Lazy}，并且使用方都通过 {@link ObjectProvider} 取，所以应用启动时既不创建 Bean 也不加载 ONNX 模型；
     * 只有第一次导入文档或第一次检索才真正初始化。这样打包后的应用启动不会被模型拖慢，模型初始化失败也只让那一次导入/检索失败， 不会让整个应用起不来。
     */
    @Bean
    @Lazy
    public TextEmbedder textEmbedder() {
        return new LocalTextEmbedder(new BgeSmallZhV15QuantizedEmbeddingModel());
    }

    @Bean
    public KnowledgeImportService knowledgeImportService(
            DocumentRepository documentRepository,
            DocumentTextParser documentTextParser,
            ObjectProvider<TextEmbedder> textEmbedder,
            KnowledgeIndex knowledgeIndex) {
        return new KnowledgeImportService(
                documentRepository, documentTextParser, textEmbedder::getObject, knowledgeIndex);
    }
}
