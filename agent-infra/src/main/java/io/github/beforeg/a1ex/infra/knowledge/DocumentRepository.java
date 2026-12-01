package io.github.beforeg.a1ex.infra.knowledge;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** 文档与切块表的读写（向量在 M4-2 再补）。 */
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

    /** 保存文档与切块（同一个事务，出错全部回滚）。 */
    public DocumentInfo save(
            String title,
            String sourcePath,
            DocumentFormat format,
            long sizeBytes,
            String sha256,
            List<String> chunks) {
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
                                "INSERT INTO chunk (id, document_id, ordinal, content, created_at)"
                                        + " VALUES (?, ?, ?, ?, ?)")) {
                    for (int ordinal = 0; ordinal < chunks.size(); ordinal++) {
                        insertChunk.setString(1, UUID.randomUUID().toString());
                        insertChunk.setString(2, id);
                        insertChunk.setInt(3, ordinal);
                        insertChunk.setString(4, chunks.get(ordinal));
                        insertChunk.setString(5, createdAt);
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
