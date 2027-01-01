package io.a1ex.rag;

import io.a1ex.common.error.*;
import io.a1ex.common.util.LexicalVectors;
import io.a1ex.storage.*;
import io.a1ex.storage.repo.RagRepository;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import static org.assertj.core.api.Assertions.*;

class DocumentPipelineTest {
    final DocumentParser parser = new DocumentParser();

    @Test void pdfPreservesPageNumbers() throws Exception {
        try (var doc = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            for (int i = 1; i <= 2; i++) {
                var page = new PDPage();
                doc.addPage(page);
                try (var stream = new PDPageContentStream(doc, page)) {
                    stream.beginText();
                    stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    stream.newLineAtOffset(50, 500);
                    stream.showText("Page " + i);
                    stream.endText();
                }
            }
            doc.save(bytes);
            var pages = parser.parse("book.pdf", bytes.toByteArray());
            assertThat(pages).hasSize(2);
            assertThat(pages.getLast().number()).isEqualTo(2);
            assertThat(pages.getLast().content()).contains("Page 2").doesNotContain("Page 1");
        }
    }

    byte[] docx(String xml) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(xml.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    @Test void docxParagraphsTablesAndXmlRestrictions() throws Exception {
        var xml = """
                <w:document xmlns:w="urn:word"><w:body>
                <w:p><w:r><w:t>欢迎</w:t></w:r></w:p>
                <w:tbl><w:tr><w:tc><w:p><w:r><w:t>价格</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
                </w:body></w:document>
                """;
        assertThat(parser.parse("demo.docx", docx(xml)).getFirst().content()).contains("欢迎\n价格");
        assertThatThrownBy(() -> parser.parse("demo.docx", docx("<!DOCTYPE x [<!ENTITY a SYSTEM 'file:///x'>]>" + xml)))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> parser.parse("large.docx", docx("a".repeat(DocumentParser.MAX_BYTES + 1))))
                .isInstanceOf(ValidationException.class);
    }

    @ParameterizedTest @ValueSource(strings = {"md", "json", "ts", "tsx", "java", "py", "csv", "yaml", "html"})
    void plainTextAndHtml(String extension) {
        String text = extension.equals("html") ? "<script>bad</script><style>bad</style><p>你好</p>" : "你好";
        assertThat(parser.parse("a." + extension, text.getBytes(StandardCharsets.UTF_8)).getFirst().content()).isEqualTo("你好");
    }

    @Test void markdownHeadingsCodeAndOverlap() {
        String code = "~~~java\n# not a heading\nint i = 0;\n~~~";
        var slices = new DocumentChunker(60, 10).split(List.of(new DocumentParser.Page(2,
                "# Demo\nintro\n" + code + "\n## Next\n" + "abc".repeat(60))));
        assertThat(slices.get(1).content()).isEqualTo(code);
        assertThat(slices.get(1).section()).isEqualTo("Demo");
        assertThat(slices.getLast().section()).isEqualTo("Next");
        assertThat(slices.get(3).content()).startsWith(slices.get(2).content().substring(50));
    }

    @Test void bilingualVectorsAreDeterministicNormalizedAndDistinct() {
        var model = new HashedLexicalVectorProvider();
        var vector = model.embed("向量 Retrieval");
        assertThat(vector).containsExactly(model.embed("向量 retrieval"));
        assertThat(LexicalVectors.dot(vector, vector)).isCloseTo(1, within(.0001));
        assertThat(LexicalVectors.dot(vector, model.embed("清晨咖啡"))).isLessThan(.2);
        assertThat(CjkTokenizer.terms("混合检索")).contains("混合", "合检", "检索");
    }

    @Test void chineseHybridRankingDedupScopeAndCascade(@TempDir Path dir) throws Exception {
        try (var db = new SqliteDatabase(new DataDirectoryLayout(dir))) {
            new SchemaMigrator(db).migrate();
            var rag = new HybridRagService(db, new HashedLexicalVectorProvider());
            String id = rag.create("notes", null, null).collection().id();
            var text = "明天学习混合检索系统，包含向量召回和关键词排序。".getBytes(StandardCharsets.UTF_8);
            String doc = rag.upload(id, "a.md", null, text).id();
            assertThat(rag.upload(id, "copy.txt", null, text).id()).isEqualTo(doc);
            rag.upload(id, "tea.md", null, "茶叶与咖啡".getBytes(StandardCharsets.UTF_8));
            var hit = rag.search("混合检索", List.of(id), 1).getFirst();
            assertThat(hit.docId()).isEqualTo(doc);
            assertThat(hit.vectorScore()).isPositive();
            assertThat(hit.lexicalScore()).isPositive();
            assertThat(hit.rrfScore()).isCloseTo(2.0 / 61, within(1e-7));
            assertThat(rag.search("混合检索", List.of("other"), 5)).isEmpty();
            assertThat(rag.listCollections().getFirst().documentCount()).isEqualTo(2);
            rag.deleteCollection(id);
            assertThat(new RagRepository(db).listChunks()).isEmpty();
            assertThat(rag.search("混合检索", null, 5)).isEmpty();
        }
    }

    @Test void directoryImportIsBoundedAndDoesNotFollowLinks(@TempDir Path dir) throws Exception {
        try (var db = new SqliteDatabase(new DataDirectoryLayout(dir.resolve("data")))) {
            new SchemaMigrator(db).migrate();
            var rag = new HybridRagService(db, new HashedLexicalVectorProvider());
            String id = rag.create("notes", null, null).collection().id();
            var folder = Files.createDirectories(dir.resolve("files"));
            Files.writeString(folder.resolve("a.md"), "demo");
            Files.writeString(Files.createDirectories(folder.resolve("sub")).resolve("b.md"), "second");
            assertThat(rag.importPath(id, folder.toString(), false)).hasSize(1);
            assertThat(rag.importPath(id, folder.toString(), true)).hasSize(2);
            if (dir.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.createSymbolicLink(folder.resolve("escape"), dir);
                assertThatThrownBy(() -> rag.importPath(id, folder.toString(), true)).isInstanceOf(SecurityViolationException.class);
            }
            assertThatThrownBy(() -> rag.importPath(id, folder.resolve(".vault.key").toString(), false))
                    .isInstanceOf(SecurityViolationException.class);
        }
    }

    @Test void legacyChunksAreIndexedOnlyWhenNeeded(@TempDir Path dir) {
        try (var db = new SqliteDatabase(new DataDirectoryLayout(dir))) {
            new SchemaMigrator(db).migrate();
            var repo = new RagRepository(db);
            var time = java.time.Instant.EPOCH;
            repo.saveCollection(new io.a1ex.common.model.RagCollection("c", "legacy", null, null, time));
            repo.saveDocument(new io.a1ex.common.model.RagDocument("d", "c", "old.md", null, "hash", time));
            repo.saveChunk(new io.a1ex.common.model.RagChunk("i", "d", 0, "旧版中文资料", null, null, null));
            assertThat(repo.unindexed()).hasSize(1);
            var rag = new HybridRagService(db, new HashedLexicalVectorProvider());
            assertThat(repo.unindexed()).isEmpty();
            assertThat(rag.search("中文", List.of("c"), 1).getFirst().lexicalScore()).isPositive();
            repo.saveChunk(new io.a1ex.common.model.RagChunk("i", "d", 0, "更新资料", null, null, null));
            assertThat(repo.unindexed()).hasSize(1);
            new HybridRagService(db, new HashedLexicalVectorProvider());
            assertThat(repo.lexical(CjkTokenizer.query("中文"), List.of("d"), 1)).isEmpty();
        }
    }
}
