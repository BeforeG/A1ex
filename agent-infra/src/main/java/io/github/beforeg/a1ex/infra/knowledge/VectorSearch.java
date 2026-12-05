package io.github.beforeg.a1ex.infra.knowledge;

import java.util.List;

/**
 * 向量检索的最小接口：内存索引与按账号的门面都实现它，检索器只依赖这个接口。
 *
 * <p>这样单元测试可以直接用 {@link EmbeddingIndex}，生产环境注入按当前账号分索引的 {@link KnowledgeIndex}。
 */
public interface VectorSearch {

    /** 当前可检索的切块数。 */
    int indexedChunks();

    /**
     * 检索最相近的切块。
     *
     * @param query 查询向量
     * @param topK 取前几条
     * @return 按相似度从高到低
     */
    List<EmbeddingIndex.Hit> search(float[] query, int topK);
}
