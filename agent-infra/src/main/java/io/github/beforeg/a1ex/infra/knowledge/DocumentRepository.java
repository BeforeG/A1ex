package io.github.beforeg.a1ex.infra.knowledge;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** 文档与切块表的读写。切块的向量以 BLOB 存在同一张表里，启动时由 {@link KnowledgeIndex} 载入内存。 */
public final class DocumentRepository {

    /**
     * 列表用的文档信息。
     *
     * @param id 文档 id
     * @param title 标题
     * @param sourcePath 原始文件路径（导入时保存的副本）
     * @param format 格式代码：txt/markdown/pdf/docx
     * @param sizeBytes 文件字节数
     * @param sha256 内容摘要，用来去重
     * @param chunkCount 切块数
     * @param createdAt 导入时间
     */
    public record DocumentInfo(
            String id,
            String title,
            String sourcePath,
            String format,
            long sizeBytes,
            String sha256,
            int chunkCount,
            String createdAt) {}

    /**
     * 从数据库读出来的一条带向量的切块。
     *
     * @param documentId 所属文档 id
     * @param title 文档标题
     * @param content 切块正文
     * @param embedding 向量
     */
    public record StoredChunk(String documentId, String title, String content, float[] embedding) {}

    private final DataSource dataSource;

    public DocumentRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** 按内容摘要查文档（去重用）。 */
    public Optional<DocumentInfo> findBySha256(String sha256) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT id, title, source_path, format, size_bytes, sha256, chunk_count, created_at"
                                        + " FROM document WHERE sha256 = ?")) {
            statement.setString(1, sha256);
            try (var result = statement.executeQuery()) {
                return result.next() ? Optional.of(map(result)) : Optional.empty();
            }
        } catch (Exception e) {
            throw new KnowledgeException("查询文档失败：" + e.getMessage(), e);
        }
    }

    /** 按 id 查文档。 */
    public Optional<DocumentInfo> find(String id) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT id, title, source_path, format, size_bytes, sha256, chunk_count, created_at"
                                        + " FROM document WHERE id = ?")) {
            statement.setString(1, id);
            try (var result = statement.executeQuery()) {
                return result.next() ? Optional.of(map(result)) : Optional.empty();
            }
        } catch (Exception e) {
            throw new KnowledgeException("查询文档失败：" + e.getMessage(), e);
        }
    }

    /** 全部文档，按导入时间倒序。 */
    public List<DocumentInfo> list() {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT id, title, source_path, format, size_bytes, sha256, chunk_count, created_at"
                                        + " FROM document ORDER BY created_at DESC, title ASC");
                var result = statement.executeQuery()) {
            var documents = new java.util.ArrayList<DocumentInfo>();
            while (result.next()) {
                documents.add(map(result));
            }
            return List.copyOf(documents);
        } catch (Exception e) {
            throw new KnowledgeException("读取文档列表失败：" + e.getMessage(), e);
        }
    }

    /**
     * 读出所有带向量的切块（启动时载入内存索引用）。按文档、序号排序，同一篇文档的切块连在一起。
     *
     * @return 带向量的切块；旧数据没有向量时跳过
     */
    public List<StoredChunk> loadEmbeddedChunks() {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT c.document_id, d.title, c.content, c.embedding"
                                        + " FROM chunk c JOIN document d ON d.id = c.document_id"
                                        + " WHERE c.embedding IS NOT NULL"
                                        + " ORDER BY c.document_id, c.ordinal");
                var result = statement.executeQuery()) {
            var chunks = new java.util.ArrayList<StoredChunk>();
            while (result.next()) {
                chunks.add(
                        new StoredChunk(
                                result.getString("document_id"),
                                result.getString("title"),
                                result.getString("content"),
                                EmbeddingCodec.decode(result.getBytes("embedding"))));
            }
            return List.copyOf(chunks);
        } catch (Exception e) {
            throw new KnowledgeException("读取切块向量失败：" + e.getMessage(), e);
        }
    }

    /** 切块总数（含没有向量的旧数据）。 */
    public int countChunks() {
        return count("SELECT COUNT(*) FROM chunk");
    }

    /** 还没有向量的切块数（M4-1 时期导入的旧数据）。 */
    public int countChunksWithoutEmbedding() {
        return count("SELECT COUNT(*) FROM chunk WHERE embedding IS NULL");
    }

    private int count(String sql) {
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql);
                var result = statement.executeQuery()) {
            result.next();
            return result.getInt(1);
        } catch (Exception e) {
            throw new KnowledgeException("统计切块失败：" + e.getMessage(), e);
        }
    }

    /** 保存文档与切块（同一个事务，出错全部回滚）。切块必须带向量。 */
    public DocumentInfo save(
            String title,
            String sourcePath,
            DocumentFormat format,
            long sizeBytes,
            String sha256,
            List<EmbeddedChunk> chunks) {
        if (chunks.isEmpty()) {
            throw new KnowledgeException("没有切出任何内容");
        }
        String id = UUID.randomUUID().toString();
        String createdAt = Instant.now().toString();
        try (var connection = dataSource.getConnection()) {
            boolean originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try (var insertDocument =
                        connection.prepareStatement(
                                "INSERT INTO document"
                                        + " (id, title, source_path, format, size_bytes, sha256, chunk_count, created_at)"
                                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                    insertDocument.setString(1, id);
                    insertDocument.setString(2, title);
                    insertDocument.setString(3, sourcePath);
                    insertDocument.setString(4, format.code());
                    insertDocument.setLong(5, sizeBytes);
                    insertDocument.setString(6, sha256);
                    insertDocument.setInt(7, chunks.size());
                    insertDocument.setString(8, createdAt);
                    insertDocument.executeUpdate();
                }
                try (var insertChunk =
                        connection.prepareStatement(
                                "INSERT INTO chunk (id, document_id, ordinal, content, embedding, created_at)"
                                        + " VALUES (?, ?, ?, ?, ?, ?)")) {
                    for (int ordinal = 0; ordinal < chunks.size(); ordinal++) {
                        EmbeddedChunk chunk = chunks.get(ordinal);
                        insertChunk.setString(1, UUID.randomUUID().toString());
                        insertChunk.setString(2, id);
                        insertChunk.setInt(3, ordinal);
                        insertChunk.setString(4, chunk.content());
                        insertChunk.setBytes(5, EmbeddingCodec.encode(chunk.embedding()));
                        insertChunk.setString(6, createdAt);
                        insertChunk.addBatch();
                    }
                    insertChunk.executeBatch();
                }
                connection.commit();
            } catch (Exception e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(originalAutoCommit);
            }
        } catch (KnowledgeException e) {
            throw e;
        } catch (Exception e) {
            throw new KnowledgeException("保存文档失败：" + e.getMessage(), e);
        }
        return new DocumentInfo(
                id, title, sourcePath, format.code(), sizeBytes, sha256, chunks.size(), createdAt);
    }

    /** 删除文档（切块级联删除）。 */
    public void delete(String id) {
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement("DELETE FROM document WHERE id = ?")) {
            statement.setString(1, id);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new KnowledgeException("删除文档失败：" + e.getMessage(), e);
        }
    }

    private static DocumentInfo map(java.sql.ResultSet result) throws java.sql.SQLException {
        return new DocumentInfo(
                result.getString("id"),
                result.getString("title"),
                result.getString("source_path"),
                result.getString("format"),
                result.getLong("size_bytes"),
                result.getString("sha256"),
                result.getInt("chunk_count"),
                result.getString("created_at"));
    }
}
