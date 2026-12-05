package io.github.beforeg.a1ex.infra.knowledge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * 内存向量索引：SQLite 是唯一数据来源，启动时把向量载入这里，检索只读内存。
 *
 * <p>所有向量在写入时归一化，检索时把查询向量也归一化，于是「余弦相似度」退化成一次点积， 分数范围 [-1, 1]，越大越相近。写入（导入、删除）加写锁，检索加读锁；切块数量在几千到几万级别，
 * 直接全量比较就够快，不需要近似索引。
 */
public final class EmbeddingIndex implements VectorSearch {

    /**
     * 一条检索命中。切块在索引里的 key 是「文档 id + 序号」，检索结果只需要正文和来源文档， 所以不把内部 key 暴露出去。
     *
     * @param documentId 所属文档 id
     * @param title 文档标题，用于界面标注来源
     * @param content 切块正文
     * @param score 余弦相似度，越大越相近
     */
    public record Hit(String documentId, String title, String content, double score) {}

    /** 索引里的一条：哪篇文档的哪一块、正文、归一化后的向量。 */
    private record Entry(String documentId, String title, String content, float[] vector) {}

    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<String, Entry> entries = new HashMap<>();
    private final Map<String, Set<String>> chunkIdsByDocument = new HashMap<>();
    private int dimension = -1;

    /**
     * 把一篇文档的所有切块放进索引（重复加入同一文档会先清掉旧的）。
     *
     * @param documentId 文档 id
     * @param title 文档标题
     * @param chunks 带向量的切块，不能为空
     * @throws KnowledgeException 向量维度不一致或出现零向量时
     */
    public void add(String documentId, String title, List<EmbeddedChunk> chunks) {
        if (documentId == null || documentId.isBlank()) {
            throw new IllegalArgumentException("文档 id 不能为空");
        }
        if (chunks == null || chunks.isEmpty()) {
            throw new IllegalArgumentException("没有可入索引的切块");
        }
        List<Entry> prepared = new ArrayList<>(chunks.size());
        int expectedDimension = -1;
        for (EmbeddedChunk chunk : chunks) {
            float[] vector = normalize(chunk.embedding());
            expectedDimension = vector.length;
            prepared.add(new Entry(documentId, title, chunk.content(), vector));
        }
        lock.writeLock().lock();
        try {
            if (dimension != -1 && dimension != expectedDimension) {
                throw new KnowledgeException(
                        "向量维度不一致：索引是 " + dimension + " 维，这次是 " + expectedDimension + " 维");
            }
            removeDocumentLocked(documentId);
            dimension = expectedDimension;
            Set<String> ids = new HashSet<>();
            for (int ordinal = 0; ordinal < prepared.size(); ordinal++) {
                String chunkId = documentId + "#" + ordinal;
                entries.put(chunkId, prepared.get(ordinal));
                ids.add(chunkId);
            }
            chunkIdsByDocument.put(documentId, ids);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * 删掉一篇文档的全部向量；删除后检索不到这些切块。
     *
     * @param documentId 文档 id
     * @return 实际移除的切块数
     */
    public int removeDocument(String documentId) {
        lock.writeLock().lock();
        try {
            int removed = removeDocumentLocked(documentId);
            if (entries.isEmpty()) {
                dimension = -1;
            }
            return removed;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * 找出与查询向量最相近的若干切块。
     *
     * @param query 查询向量（模型算出来的原始向量即可，这里会归一化）
     * @param topK 取前几条，必须大于 0
     * @return 按相似度从高到低排序的命中；索引为空时返回空列表
     */
    public List<Hit> search(float[] query, int topK) {
        if (topK <= 0) {
            throw new IllegalArgumentException("topK 必须大于 0");
        }
        float[] normalized = normalize(query);
        lock.readLock().lock();
        try {
            if (entries.isEmpty()) {
                return List.of();
            }
            if (dimension != -1 && normalized.length != dimension) {
                throw new KnowledgeException(
                        "查询向量维度不一致：索引是 " + dimension + " 维，查询是 " + normalized.length + " 维");
            }
            List<Hit> hits = new ArrayList<>(entries.size());
            for (Entry value : entries.values()) {
                double score = dot(normalized, value.vector());
                hits.add(new Hit(value.documentId(), value.title(), value.content(), score));
            }
            hits.sort(
                    Comparator.comparingDouble(Hit::score)
                            .reversed()
                            .thenComparing(Hit::documentId)
                            .thenComparing(Hit::content));
            return List.copyOf(hits.subList(0, Math.min(topK, hits.size())));
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public int indexedChunks() {
        return size();
    }

    /** 索引里当前的切块数。 */
    public int size() {
        lock.readLock().lock();
        try {
            return entries.size();
        } finally {
            lock.readLock().unlock();
        }
    }

    /** 向量的维度；索引为空时是 -1。 */
    public int dimension() {
        lock.readLock().lock();
        try {
            return dimension;
        } finally {
            lock.readLock().unlock();
        }
    }

    private int removeDocumentLocked(String documentId) {
        Set<String> ids = chunkIdsByDocument.remove(documentId);
        if (ids == null) {
            return 0;
        }
        for (String id : ids) {
            entries.remove(id);
        }
        return ids.size();
    }

    /** 归一化；零向量无法计算方向，直接拒绝。 */
    private static float[] normalize(float[] vector) {
        if (vector == null || vector.length == 0) {
            throw new IllegalArgumentException("向量不能为空");
        }
        double sum = 0;
        for (float value : vector) {
            if (Float.isNaN(value) || Float.isInfinite(value)) {
                throw new IllegalArgumentException("向量里不能有 NaN 或无穷大");
            }
            sum += (double) value * value;
        }
        double length = Math.sqrt(sum);
        if (length == 0) {
            throw new KnowledgeException("向量是零向量，无法计算相似度");
        }
        float[] normalized = new float[vector.length];
        for (int index = 0; index < vector.length; index++) {
            normalized[index] = (float) (vector[index] / length);
        }
        return normalized;
    }

    private static double dot(float[] left, float[] right) {
        double sum = 0;
        for (int index = 0; index < left.length; index++) {
            sum += (double) left[index] * right[index];
        }
        return sum;
    }
}
