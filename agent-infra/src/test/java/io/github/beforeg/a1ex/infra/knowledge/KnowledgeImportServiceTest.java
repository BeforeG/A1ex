package io.github.beforeg.a1ex.infra.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

/** 导入流程：坏文件不影响其它文件、重复内容跳过、进度可取、向量落库并进索引。 */
@DisplayName("知识库导入")
class KnowledgeImportServiceTest {

    @TempDir Path tempDir;

    private DocumentRepository documents;
    private EmbeddingIndex vectors;
    private KnowledgeIndex index;
    private KnowledgeImportService imports;

    @BeforeEach
    void setUp() {
        Path databaseFile = tempDir.resolve("agent.db");
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(databaseFile));
        new DatabaseMigrator(dataSource).migrate();
        documents = new DocumentRepository(dataSource);
        vectors = new EmbeddingIndex();
        index = new KnowledgeIndex(documents, vectors);
        imports =
                new KnowledgeImportService(
                        documents, new DocumentTextParser(), () -> new FakeEmbedder(), index);
    }

    @Test
    @DisplayName("坏文件只记失败，同批其它文件照常导入，重复内容跳过")
    void importsMixedBatch() throws IOException {
        Path goodTxt = write("好.txt", "第一段\n\n第二段");
        Path goodMarkdown = write("好.md", "# 标题\n\n正文");
        Path corruptPdf = tempDir.resolve("坏.pdf");
        Files.write(corruptPdf, "%PDF-1.4\n这不是一个完整的 PDF".getBytes(StandardCharsets.UTF_8));
        Path unsupported = write("图片.png", "不是图片");
        Path duplicate = write("重复.txt", "第一段\n\n第二段");

        var job = imports.start(List.of(corruptPdf, goodTxt, goodMarkdown, unsupported, duplicate));
        var finished = await(job.id());

        assertThat(finished.finished()).isTrue();
        assertThat(finished.processed()).isEqualTo(5);
        assertThat(finished.current()).isNull();
        assertThat(finished.results())
                .extracting(KnowledgeImportService.FileResult::outcome)
                .containsExactly(
                        KnowledgeImportService.Outcome.FAILED,
                        KnowledgeImportService.Outcome.IMPORTED,
                        KnowledgeImportService.Outcome.IMPORTED,
                        KnowledgeImportService.Outcome.FAILED,
                        KnowledgeImportService.Outcome.DUPLICATE);
        assertThat(finished.results().get(0).message()).contains("解析失败");
        assertThat(finished.results().get(3).message()).contains("不支持的");
        assertThat(finished.results().get(4).message()).contains("已经导入过");

        assertThat(documents.list())
                .extracting(DocumentRepository.DocumentInfo::title)
                .containsExactlyInAnyOrder("标题", "好");
        assertThat(documents.list())
                .allSatisfy(document -> assertThat(document.chunkCount()).isPositive());
    }

    @Test
    @DisplayName("导入成功后切块带向量落库，并已进内存索引")
    void importedChunksAreEmbeddedAndIndexed() throws IOException {
        Path file = write("向量.txt", "一段内容");

        var finished = await(imports.start(List.of(file)).id());

        assertThat(finished.results().get(0).outcome())
                .isEqualTo(KnowledgeImportService.Outcome.IMPORTED);
        assertThat(documents.countChunks()).isEqualTo(1);
        assertThat(documents.countChunksWithoutEmbedding()).isZero();
        assertThat(documents.loadEmbeddedChunks()).hasSize(1);
        assertThat(index.status().indexedChunks()).isEqualTo(1);
        assertThat(index.status().dimension()).isEqualTo(FakeEmbedder.DIMENSION);
        assertThat(index.search(FakeEmbedder.vector("一段内容"), 1))
                .extracting(EmbeddingIndex.Hit::content)
                .containsExactly("一段内容");
    }

    @Test
    @DisplayName("嵌入失败时文件记失败，数据库和索引里都不留东西")
    void embeddingFailureLeavesNothingBehind() throws IOException {
        KnowledgeImportService broken =
                new KnowledgeImportService(
                        documents, new DocumentTextParser(), () -> new BrokenEmbedder(), index);
        Path file = write("坏模型.txt", "一些内容");

        var job = broken.start(List.of(file));
        var finished = await(broken, job.id());

        assertThat(finished.results().get(0).outcome())
                .isEqualTo(KnowledgeImportService.Outcome.FAILED);
        assertThat(finished.results().get(0).message()).contains("向量服务不可用");
        assertThat(documents.list()).isEmpty();
        assertThat(index.status().indexedChunks()).isZero();
    }

    @Test
    @DisplayName("删除文档后索引里检索不到，切块也没了")
    void deletedDocumentIsNotSearchable() throws IOException {
        Path file = write("要删.txt", "会被删掉的内容");
        await(imports.start(List.of(file)).id());
        var document = documents.list().get(0);

        documents.delete(document.id());
        index.documentDeleted(document.id());

        assertThat(index.search(FakeEmbedder.vector("会被删掉的内容"), 5)).isEmpty();
        assertThat(documents.countChunks()).isZero();
    }

    @Test
    @DisplayName("同一个文件重复启动导入，第二次全部跳过")
    void importsSameFileTwice() throws IOException {
        Path file = write("笔记.txt", "一些内容");
        await(imports.start(List.of(file)).id());

        var second = await(imports.start(List.of(file)).id());

        assertThat(second.results())
                .extracting(KnowledgeImportService.FileResult::outcome)
                .containsExactly(KnowledgeImportService.Outcome.DUPLICATE);
        assertThat(documents.list()).hasSize(1);
        assertThat(index.status().indexedChunks()).isEqualTo(1);
    }

    @Test
    @DisplayName("查不存在的任务返回空")
    void unknownJobIsEmpty() {
        assertThat(imports.job("does-not-exist")).isEmpty();
    }

    private Path write(String name, String content) throws IOException {
        Path file = tempDir.resolve(name);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private KnowledgeImportService.ImportJob await(String jobId) {
        return await(imports, jobId);
    }

    private static KnowledgeImportService.ImportJob await(
            KnowledgeImportService service, String jobId) {
        long deadline = System.currentTimeMillis() + Duration.ofSeconds(20).toMillis();
        while (System.currentTimeMillis() < deadline) {
            var job = service.job(jobId).orElseThrow();
            if (job.finished()) {
                return job;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new AssertionError("导入任务没有在 20 秒内结束：" + jobId);
    }

    /** 确定性的假嵌入：只要正文相同向量就相同，不同正文向量不同，长度是 3。 */
    private static final class FakeEmbedder implements TextEmbedder {
        static final int DIMENSION = 3;

        static float[] vector(String text) {
            int hash = text.hashCode();
            return new float[] {1f, (hash % 7 + 7) / 7f, (hash % 11 + 11) / 11f};
        }

        @Override
        public float[] embed(String text) {
            return vector(text);
        }

        @Override
        public List<float[]> embedAll(List<String> texts) {
            return texts.stream().map(FakeEmbedder::vector).toList();
        }
    }

    /** 模拟模型加载失败。 */
    private static final class BrokenEmbedder implements TextEmbedder {
        @Override
        public float[] embed(String text) {
            throw new KnowledgeException("向量服务不可用");
        }

        @Override
        public List<float[]> embedAll(List<String> texts) {
            throw new KnowledgeException("向量服务不可用");
        }
    }
}
