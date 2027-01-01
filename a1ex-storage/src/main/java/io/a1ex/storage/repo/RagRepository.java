package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class RagRepository {
    private final Jdbc jdbc;
    private final JdbcTable<RagCollection> collections;
    private final JdbcTable<RagDocument> documents;
    private final JdbcTable<RagChunk> chunks;

    public RagRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        collections = new JdbcTable<>(jdbc, "rag_collections",
                "id, name, description, workspace_id, created_at",
                RagRepository::readCollection, v -> new Object[]{
                    v.id(), v.name(), v.description(), v.workspaceId(), v.createdAt()
                });
        documents = new JdbcTable<>(jdbc, "rag_documents",
                "id, collection_id, name, source_path, sha256, created_at",
                RagRepository::readDocument, v -> new Object[]{
                    v.id(), v.collectionId(), v.name(), v.sourcePath(), v.sha256(), v.createdAt()
                });
        chunks = new JdbcTable<>(jdbc, "rag_chunks",
                "id, doc_id, chunk_index, content, page, section, embedding",
                RagRepository::readChunk, v -> new Object[]{
                    v.id(), v.docId(), v.chunkIndex(), v.content(), v.page(), v.section(), v.embedding()
                });
    }

    private static RagCollection readCollection(ResultSet r) throws SQLException {
        return new RagCollection(
                r.getString("id"), r.getString("name"), r.getString("description"),
                r.getString("workspace_id"), Jdbc.instant(r.getString("created_at")));
    }

    public void saveCollection(RagCollection value) {
        collections.save(value);
    }

    public Optional<RagCollection> findCollection(String id) {
        return collections.find(id);
    }

    public List<RagCollection> listCollections() {
        return collections.list("ORDER BY rowid");
    }

    public boolean deleteCollection(String id) {
        return collections.delete(id);
    }

    private static RagDocument readDocument(ResultSet r) throws SQLException {
        return new RagDocument(
                r.getString("id"), r.getString("collection_id"), r.getString("name"),
                r.getString("source_path"), r.getString("sha256"),
                Jdbc.instant(r.getString("created_at")));
    }

    public void saveDocument(RagDocument value) {
        documents.save(value);
    }

    public Optional<RagDocument> findDocument(String id) {
        return documents.find(id);
    }

    public List<RagDocument> listDocuments() {
        return documents.list("ORDER BY rowid");
    }

    public boolean deleteDocument(String id) {
        return documents.delete(id);
    }

    private static RagChunk readChunk(ResultSet r) throws SQLException {
        return new RagChunk(
                r.getString("id"), r.getString("doc_id"), r.getInt("chunk_index"), r.getString("content"),
                (Integer) r.getObject("page"), r.getString("section"),
                Jdbc.vector(r.getBytes("embedding")));
    }

    public void saveChunk(RagChunk value) {
        chunks.save(value);
    }

    public Optional<RagChunk> findChunk(String id) {
        return chunks.find(id);
    }

    public List<RagChunk> listChunks() {
        return chunks.list("ORDER BY rowid");
    }

    public record Counts(int documentCount, int chunkCount) {}
    public record LexicalHit(String id, double score) {}

    public Counts counts(String collectionId) {
        return jdbc.query("""
                SELECT count(DISTINCT d.id), count(c.id) FROM rag_documents d
                LEFT JOIN rag_chunks c ON d.id=c.doc_id WHERE d.collection_id=?
                """, r -> new Counts(r.getInt(1), r.getInt(2)), collectionId).getFirst();
    }

    public void characterCount(String docId, int count) {
        jdbc.update("UPDATE rag_documents SET char_count=? WHERE id=?", count, docId);
    }

    public int[] documentStats(String docId) {
        return jdbc.query("""
                SELECT char_count, (SELECT count(*) FROM rag_chunks WHERE doc_id = d.id)
                FROM rag_documents d WHERE d.id=?
                """, r -> new int[]{r.getInt(1), r.getInt(2)}, docId).getFirst();
    }

    public List<RagChunk> unindexed() {
        return chunks.list("WHERE rowid NOT IN (SELECT rowid FROM rag_terms_fts)");
    }

    public void index(String chunkId, String terms) {
        jdbc.update("INSERT OR REPLACE INTO rag_terms_fts(rowid, terms) SELECT rowid, ? FROM rag_chunks WHERE id=?",
                terms, chunkId);
    }

    public List<LexicalHit> lexical(String expression, List<String> docIds, int limit) {
        return jdbc.query("""
                SELECT c.id, -bm25(rag_terms_fts) AS score FROM rag_terms_fts
                JOIN rag_chunks c ON c.rowid=rag_terms_fts.rowid
                WHERE rag_terms_fts MATCH ? AND c.doc_id IN (SELECT value FROM json_each(?))
                ORDER BY score DESC, c.id LIMIT ?
                """, r -> new LexicalHit(r.getString(1), r.getDouble(2)), expression, docIds, limit);
    }

    public List<RagChunk> forDocuments(List<String> ids) {
        return chunks.list("WHERE doc_id IN (SELECT value FROM json_each(?))", ids);
    }

    public boolean deleteChunk(String id) {
        return chunks.delete(id);
    }

    public List<RagDocument> documents(String collectionId) {
        return documents.list("WHERE collection_id = ? ORDER BY created_at", collectionId);
    }

    public Optional<RagDocument> byHash(String collectionId, String sha256) {
        return documents.list("WHERE collection_id = ? AND sha256 = ?", collectionId, sha256).stream().findFirst();
    }

    public List<RagChunk> chunks(String docId) {
        return chunks.list("WHERE doc_id = ? ORDER BY chunk_index", docId);
    }

    public List<RagSearchResult> search(String collectionId, String query, int limit) {
        if (query.isBlank() || limit < 1) return List.of();
        String phrase = "\"" + query.replace("\"", "\"\"") + "\"";
        return jdbc.query("""
                SELECT c.*, d.name, d.source_path, -bm25(rag_chunks_fts) AS score
                FROM rag_chunks_fts JOIN rag_chunks c ON c.rowid = rag_chunks_fts.rowid
                JOIN rag_documents d ON d.id = c.doc_id
                WHERE rag_chunks_fts MATCH ? AND d.collection_id = ?
                ORDER BY score DESC, c.id LIMIT ?
                """, r -> new RagSearchResult(readChunk(r), r.getString("name"), r.getString("source_path"),
                r.getDouble("score"), 0, r.getDouble("score")), phrase, collectionId, limit);
    }
}
