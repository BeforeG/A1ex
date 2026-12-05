package io.github.beforeg.a1ex.infra.knowledge;

import io.github.beforeg.a1ex.infra.db.UserContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 知识库索引的门面：负责「库里 ↔ 内存索引」的同步。
 *
 * <p>多用户版每个账号一份内存索引：SQLite 是唯一数据来源，账号第一次用到知识库时把它的向量读进内存；导入成功加入、删除移除。 检索不查库，见 {@link
 * #search}。测试/单用户模式用两参构造固定一份索引。
 */
public final class KnowledgeIndex implements VectorSearch {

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

    /** 没有账号上下文时用的索引 key（启动/维护任务走中心库）。 */
    private static final String DEFAULT_KEY = "__default__";

    private final DocumentRepository documents;
    private final Map<String, EmbeddingIndex> indexes = new ConcurrentHashMap<>();

    /** 固定索引：测试或单用户模式用，非空时不再按账号分。 */
    private final EmbeddingIndex fixedIndex;

    /** 正式构造：按当前登录账号懒加载各自的索引。 */
    public KnowledgeIndex(DocumentRepository documents) {
        this.documents = documents;
        this.fixedIndex = null;
    }

    /** 测试/单用户构造：所有调用共用同一份索引。 */
    public KnowledgeIndex(DocumentRepository documents, EmbeddingIndex index) {
        this.documents = documents;
        this.fixedIndex = index;
    }

    /**
     * 把库里已有的向量载入索引。没有向量的旧切块会被跳过并计入 {@link Status}。
     *
     * @return 载入的切块数
     */
    public int loadFromDatabase() {
        return loadInto(index());
    }

    /**
     * 导入成功后把这篇文档的切块放进当前账号的索引。
     *
     * @param documentId 文档 id
     * @param title 文档标题
     * @param chunks 带向量的切块
     */
    public void documentImported(String documentId, String title, List<EmbeddedChunk> chunks) {
        index().add(documentId, title, chunks);
    }

    /**
     * 删除文档后同步移除它的向量。
     *
     * @param documentId 文档 id
     * @return 移除的切块数
     */
    public int documentDeleted(String documentId) {
        if (fixedIndex == null && UserContext.current().isEmpty()) {
            // 没有账号上下文（启动/维护/测试直接清理）时，把每个账号缓存里的这篇文档都清掉
            int removed = 0;
            for (EmbeddingIndex cached : indexes.values()) {
                removed += cached.removeDocument(documentId);
            }
            return removed;
        }
        return index().removeDocument(documentId);
    }

    /**
     * 检索最相近的切块。
     *
     * @param query 查询向量
     * @param topK 取前几条
     * @return 按相似度从高到低
     */
    public List<EmbeddingIndex.Hit> search(float[] query, int topK) {
        return index().search(query, topK);
    }

    /** 当前账号已入索引的切块数。 */
    public int indexedChunks() {
        return index().size();
    }

    /** 当前账号的状态快照。 */
    public Status status() {
        EmbeddingIndex current = index();
        return new Status(
                documents.list().size(),
                documents.countChunks(),
                current.size(),
                documents.countChunksWithoutEmbedding(),
                current.dimension());
    }

    /** 当前账号（或固定/默认）的索引。 */
    private EmbeddingIndex index() {
        if (fixedIndex != null) {
            return fixedIndex;
        }
        String key = UserContext.current().orElse(DEFAULT_KEY);
        return indexes.computeIfAbsent(
                key,
                ignored -> {
                    EmbeddingIndex created = new EmbeddingIndex();
                    loadInto(created);
                    return created;
                });
    }

    /** 把库里的向量读进指定索引。 */
    private int loadInto(EmbeddingIndex target) {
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
            target.add(entry.getKey(), stored.get(0).title(), chunks);
            loaded += chunks.size();
        }
        return loaded;
    }
}
