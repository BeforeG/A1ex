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

/** 导入流程：坏文件不影响其它文件、重复内容跳过、进度可取。 */
@DisplayName("知识库导入")
class KnowledgeImportServiceTest {

    @TempDir Path tempDir;

    private DocumentRepository documents;
    private KnowledgeImportService imports;

    @BeforeEach
    void setUp() throws IOException {
        Path databaseFile = tempDir.resolve("agent.db");
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(databaseFile));
        new DatabaseMigrator(dataSource).migrate();
        documents = new DocumentRepository(dataSource);
        imports = new KnowledgeImportService(documents, new DocumentTextParser());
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
    @DisplayName("同一个文件重复启动导入，第二次全部跳过")
    void importsSameFileTwice() throws IOException {
        Path file = write("笔记.txt", "一些内容");
        await(imports.start(List.of(file)).id());

        var second = await(imports.start(List.of(file)).id());

        assertThat(second.results())
                .extracting(KnowledgeImportService.FileResult::outcome)
                .containsExactly(KnowledgeImportService.Outcome.DUPLICATE);
        assertThat(documents.list()).hasSize(1);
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
        long deadline = System.currentTimeMillis() + Duration.ofSeconds(20).toMillis();
        while (System.currentTimeMillis() < deadline) {
            var job = imports.job(jobId).orElseThrow();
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
}
