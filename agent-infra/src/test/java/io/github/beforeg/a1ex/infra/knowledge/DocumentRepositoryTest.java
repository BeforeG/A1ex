package io.github.beforeg.a1ex.infra.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import java.nio.file.Path;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

/** 文档与切块的存储：去重、级联删除、事务失败不留半条数据、向量随切块落库。 */
@DisplayName("文档存储")
class DocumentRepositoryTest {

    private record Repos(DocumentRepository documents, DataSource dataSource) {}

    private static Repos create(Path databaseFile) {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(databaseFile));
        new DatabaseMigrator(dataSource).migrate();
        return new Repos(new DocumentRepository(dataSource), dataSource);
    }

    /** 测试用的切块：正文不同，向量也不同，方便断言读回来的是同一条。 */
    private static EmbeddedChunk chunk(String content) {
        return new EmbeddedChunk(content, new float[] {1.0f, content.length(), 0.5f});
    }

    @Test
    @DisplayName("保存后能按 id、摘要查到，并在列表里出现")
    void savesAndFinds(@TempDir Path tempDir) {
        Repos repos = create(tempDir.resolve("agent.db"));

        var document =
                repos.documents()
                        .save(
                                "笔记",
                                "C:\\\\imports\\\\笔记.txt",
                                DocumentFormat.TXT,
                                1024,
                                "abc123",
                                List.of(chunk("第一块"), chunk("第二块"), chunk("第三块")));

        assertThat(document.chunkCount()).isEqualTo(3);
        assertThat(repos.documents().find(document.id())).contains(document);
        assertThat(repos.documents().findBySha256("abc123")).contains(document);
        assertThat(repos.documents().list()).extracting(d -> d.title()).containsExactly("笔记");
    }

    @Test
    @DisplayName("向量和切块一起落库，重启后能原样读回")
    void persistsEmbeddings(@TempDir Path tempDir) {
        Repos repos = create(tempDir.resolve("agent.db"));
        float[] first = {0.25f, -0.5f, 0.75f};
        float[] second = {1.0f, 2.0f, 3.0f};
        var document =
                repos.documents()
                        .save(
                                "向量",
                                "a.txt",
                                DocumentFormat.TXT,
                                10,
                                "h-vector",
                                List.of(
                                        new EmbeddedChunk("一", first),
                                        new EmbeddedChunk("二", second)));

        List<DocumentRepository.StoredChunk> loaded = repos.documents().loadEmbeddedChunks();

        assertThat(loaded).hasSize(2);
        assertThat(loaded)
                .allSatisfy(stored -> assertThat(stored.documentId()).isEqualTo(document.id()));
        assertThat(loaded).extracting(DocumentRepository.StoredChunk::title).containsOnly("向量");
        assertThat(loaded)
                .extracting(DocumentRepository.StoredChunk::content)
                .containsExactly("一", "二");
        assertThat(loaded.get(0).embedding()).containsExactly(first);
        assertThat(loaded.get(1).embedding()).containsExactly(second);
        assertThat(repos.documents().countChunks()).isEqualTo(2);
        assertThat(repos.documents().countChunksWithoutEmbedding()).isZero();
    }

    @Test
    @DisplayName("旧数据里没有向量的切块不计入载入，但会被统计出来")
    void skipsChunksWithoutEmbedding(@TempDir Path tempDir) throws Exception {
        Repos repos = create(tempDir.resolve("agent.db"));
        var document =
                repos.documents()
                        .save("旧", "a.txt", DocumentFormat.TXT, 10, "h-old", List.of(chunk("有向量")));
        try (var connection = repos.dataSource().getConnection();
                var statement =
                        connection.prepareStatement(
                                "INSERT INTO chunk (id, document_id, ordinal, content, embedding, created_at)"
                                        + " VALUES ('legacy-1', ?, 1, '没有向量', NULL, '2026-01-01T00:00:00Z')")) {
            statement.setString(1, document.id());
            statement.executeUpdate();
        }

        assertThat(repos.documents().loadEmbeddedChunks()).hasSize(1);
        assertThat(repos.documents().countChunks()).isEqualTo(2);
        assertThat(repos.documents().countChunksWithoutEmbedding()).isEqualTo(1);
    }

    @Test
    @DisplayName("相同摘要重复导入被拒绝，已有文档不受影响")
    void rejectsDuplicateSha256(@TempDir Path tempDir) {
        Repos repos = create(tempDir.resolve("agent.db"));
        repos.documents().save("一", "a.txt", DocumentFormat.TXT, 10, "same", List.of(chunk("内容")));

        assertThatThrownBy(() ->
                        repos.documents()
                                .save(
                                        "二",
                                        "b.txt",
                                        DocumentFormat.TXT,
                                        10,
                                        "same",
                                        List.of(chunk("内容"))))
                .isInstanceOf(KnowledgeException.class)
                .hasMessageContaining("保存文档失败");
        assertThat(repos.documents().list()).hasSize(1);
    }

    @Test
    @DisplayName("删除文档时切块级联删除")
    void deleteCascadesChunks(@TempDir Path tempDir) throws Exception {
        Repos repos = create(tempDir.resolve("agent.db"));
        var document =
                repos.documents()
                        .save(
                                "笔记",
                                "a.txt",
                                DocumentFormat.TXT,
                                10,
                                "h1",
                                List.of(chunk("一"), chunk("二")));

        repos.documents().delete(document.id());

        assertThat(repos.documents().find(document.id())).isEmpty();
        try (var connection = repos.dataSource().getConnection();
                var statement = connection.prepareStatement("SELECT COUNT(*) FROM chunk");
                var result = statement.executeQuery()) {
            result.next();
            assertThat(result.getInt(1)).isZero();
        }
    }

    @Test
    @DisplayName("没有切块时不保存")
    void rejectsEmptyChunks(@TempDir Path tempDir) {
        Repos repos = create(tempDir.resolve("agent.db"));

        assertThatThrownBy(() ->
                        repos.documents()
                                .save("空", "a.txt", DocumentFormat.TXT, 10, "h2", List.of()))
                .isInstanceOf(KnowledgeException.class)
                .hasMessageContaining("没有切出任何内容");
    }
}
