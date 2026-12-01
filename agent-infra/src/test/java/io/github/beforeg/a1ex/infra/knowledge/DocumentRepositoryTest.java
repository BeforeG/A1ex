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

/** 文档与切块的存储：去重、级联删除、事务失败不留半条数据。 */
@DisplayName("文档存储")
class DocumentRepositoryTest {

    private record Repos(DocumentRepository documents, DataSource dataSource) {}

    private static Repos create(Path databaseFile) {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(databaseFile));
        new DatabaseMigrator(dataSource).migrate();
        return new Repos(new DocumentRepository(dataSource), dataSource);
    }

    @Test
    @DisplayName("保存后能按 id、摘要查到，并在列表里出现")
    void savesAndFinds(@TempDir Path tempDir) {
        Repos repos = create(tempDir.resolve("agent.db"));

        var document =
                repos.documents()
                        .save(
                                "笔记",
                                "C:\\imports\\笔记.txt",
                                DocumentFormat.TXT,
                                1024,
                                "abc123",
                                List.of("第一块", "第二块", "第三块"));

        assertThat(document.chunkCount()).isEqualTo(3);
        assertThat(repos.documents().find(document.id())).contains(document);
        assertThat(repos.documents().findBySha256("abc123")).contains(document);
        assertThat(repos.documents().list()).extracting(d -> d.title()).containsExactly("笔记");
    }

    @Test
    @DisplayName("相同摘要重复导入被拒绝，已有文档不受影响")
    void rejectsDuplicateSha256(@TempDir Path tempDir) {
        Repos repos = create(tempDir.resolve("agent.db"));
        repos.documents().save("一", "a.txt", DocumentFormat.TXT, 10, "same", List.of("内容"));

        assertThatThrownBy(() ->
                        repos.documents()
                                .save("二", "b.txt", DocumentFormat.TXT, 10, "same", List.of("内容")))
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
                        .save("笔记", "a.txt", DocumentFormat.TXT, 10, "h1", List.of("一", "二"));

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
