package io.github.beforeg.a1ex.infra.knowledge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 知识库索引的门面：负责「库里 ↔ 内存索引」的同步。
 *
 * <p>SQLite 是唯一数据来源：应用启动时 {@link #loadFromDatabase()} 把所有向量读进 {@link EmbeddingIndex}；
 * 导入成功后把新切块加进索引；删除文档时同时从索引移除，删完就检索不到。检索本身不查库，见 {@link #search}。
 */
public final class KnowledgeIndex {

    /**
     * 知识库当前状态，给接口和界面做验收用。
     *
     * @param documents 文档数
     * @param chunks 切块总数
     * @param indexedChunks 已载入内存索引的切块数
     * @param chunksWithoutEmbedding 还没有向量的旧切块数
     * @param dimension 向量维度，索引为空时是 -1
     */
    public record Status(
            long documents,
            int chunks,
            int indexedChunks,
            int chunksWithoutEmbedding,
            int dimension) {}

    private final DocumentRepository documents;
    private final EmbeddingIndex index;

    public KnowledgeIndex(DocumentRepository documents, EmbeddingIndex index) {
        this.documents = documents;
        this.index = index;
    }

    /**
     * 启动时把库里已有的向量载入内存索引。没有向量的旧切块会被跳过并计入 {@link Status}。
     *
     * @return 载入的切块数
     */
    public int loadFromDatabase() {
        Map<String, List<DocumentRepository.StoredChunk>> byDocument = new LinkedHashMap<>();
        for (DocumentRepository.StoredChunk chunk : documents.loadEmbeddedChunks()) {
            byDocument.computeIfAbsent(chunk.documentId(), key -> new ArrayList<>()).add(chunk);
        }
        int loaded = 0;
        for (Map.Entry<String, List<DocumentRepository.StoredChunk>> entry :
                byDocument.entrySet()) {
            List<DocumentRepository.StoredChunk> stored = entry.getValue();
            List<EmbeddedChunk> chunks = new ArrayList<>(stored.size());
            for (DocumentRepository.StoredChunk chunk : stored) {
                chunks.add(new EmbeddedChunk(chunk.content(), chunk.embedding()));
            }
            index.add(entry.getKey(), stored.get(0).title(), chunks);
            loaded += chunks.size();
        }
        return loaded;
    }

    /**
     * 导入成功后把这篇文档的切块放进内存索引。
     *
     * @param documentId 文档 id
     * @param title 文档标题
     * @param chunks 带向量的切块
     */
    public void documentImported(String documentId, String title, List<EmbeddedChunk> chunks) {
        index.add(documentId, title, chunks);
    }

    /**
     * 删除文档后同步移除它的向量。
     *
     * @param documentId 文档 id
     * @return 移除的切块数
     */
    public int documentDeleted(String documentId) {
        return index.removeDocument(documentId);
    }

    /**
     * 检索最相近的切块。
     *
     * @param query 查询向量
     * @param topK 取前几条
     * @return 按相似度从高到低
     */
    public List<EmbeddingIndex.Hit> search(float[] query, int topK) {
        return index.search(query, topK);
    }

    /** 当前状态快照。 */
    public Status status() {
        return new Status(
                documents.list().size(),
                documents.countChunks(),
                index.size(),
                documents.countChunksWithoutEmbedding(),
                index.dimension());
    }
}
