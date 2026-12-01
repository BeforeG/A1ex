package io.github.beforeg.a1ex.infra.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import java.nio.file.Path;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

/** 知识库索引门面：启动载入、导入加入、删除移除、状态统计。 */
@DisplayName("知识库索引")
class KnowledgeIndexTest {

    private record Fixture(
            DataSource dataSource, DocumentRepository documents, KnowledgeIndex index) {}

    private static Fixture create(Path databaseFile) {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(databaseFile));
        new DatabaseMigrator(dataSource).migrate();
        DocumentRepository documents = new DocumentRepository(dataSource);
        return new Fixture(
                dataSource, documents, new KnowledgeIndex(documents, new EmbeddingIndex()));
    }

    private static EmbeddedChunk chunk(String content, float first, float second) {
        return new EmbeddedChunk(content, new float[] {first, second});
    }

    @Test
    @DisplayName("启动载入：库里已有的向量重建出内存索引")
    void loadsIndexAtStartup(@TempDir Path tempDir) {
        Fixture fixture = create(tempDir.resolve("agent.db"));
        fixture.documents()
                .save(
                        "笔记",
                        "a.txt",
                        DocumentFormat.TXT,
                        10,
                        "h1",
                        List.of(chunk("第一段", 1f, 0f), chunk("第二段", 0f, 1f)));

        int loaded = fixture.index().loadFromDatabase();

        assertThat(loaded).isEqualTo(2);
        assertThat(fixture.index().search(new float[] {1f, 0f}, 5))
                .extracting(EmbeddingIndex.Hit::content)
                .containsExactly("第一段", "第二段");
        assertThat(fixture.index().status()).isEqualTo(new KnowledgeIndex.Status(1, 2, 2, 0, 2));
    }

    @Test
    @DisplayName("导入的文档加入索引后按正文能检索到")
    void importedDocumentIsSearchable(@TempDir Path tempDir) {
        Fixture fixture = create(tempDir.resolve("agent.db"));
        var document =
                fixture.documents()
                        .save(
                                "笔记",
                                "a.txt",
                                DocumentFormat.TXT,
                                10,
                                "h1",
                                List.of(chunk("内容", 1f, 0f)));

        fixture.index()
                .documentImported(document.id(), document.title(), List.of(chunk("内容", 1f, 0f)));

        assertThat(fixture.index().search(new float[] {1f, 0f}, 1))
                .extracting(EmbeddingIndex.Hit::title)
                .containsExactly("笔记");
    }

    @Test
    @DisplayName("删除文档后从索引移除，状态同步更新")
    void deletedDocumentLeavesIndex(@TempDir Path tempDir) {
        Fixture fixture = create(tempDir.resolve("agent.db"));
        var document =
                fixture.documents()
                        .save(
                                "笔记",
                                "a.txt",
                                DocumentFormat.TXT,
                                10,
                                "h1",
                                List.of(chunk("内容", 1f, 0f)));
        fixture.index()
                .documentImported(document.id(), document.title(), List.of(chunk("内容", 1f, 0f)));

        fixture.documents().delete(document.id());
        int removed = fixture.index().documentDeleted(document.id());

        assertThat(removed).isEqualTo(1);
        assertThat(fixture.index().search(new float[] {1f, 0f}, 5)).isEmpty();
        assertThat(fixture.index().status()).isEqualTo(new KnowledgeIndex.Status(0, 0, 0, 0, -1));
    }

    @Test
    @DisplayName("旧切块没有向量时载入跳过，并在状态里报出来")
    void reportsChunksWithoutEmbedding(@TempDir Path tempDir) throws Exception {
        Fixture fixture = create(tempDir.resolve("agent.db"));
        var document =
                fixture.documents()
                        .save(
                                "旧",
                                "a.txt",
                                DocumentFormat.TXT,
                                10,
                                "h1",
                                List.of(chunk("有向量", 1f, 0f)));
        try (var connection = fixture.dataSource().getConnection();
                var statement =
                        connection.prepareStatement(
                                "INSERT INTO chunk (id, document_id, ordinal, content, embedding, created_at)"
                                        + " VALUES ('legacy-1', ?, 1, '没有向量', NULL, '2026-01-01T00:00:00Z')")) {
            statement.setString(1, document.id());
            statement.executeUpdate();
        }

        int loaded = fixture.index().loadFromDatabase();

        assertThat(loaded).isEqualTo(1);
        assertThat(fixture.index().status()).isEqualTo(new KnowledgeIndex.Status(1, 2, 1, 1, 2));
    }
}
