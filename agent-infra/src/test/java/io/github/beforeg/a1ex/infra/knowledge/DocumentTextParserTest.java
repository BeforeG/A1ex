package io.github.beforeg.a1ex.infra.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 四种格式的解析：纯文本、Markdown、PDF、DOCX，以及坏文件/空文件的失败分支。 */
@DisplayName("文档解析")
class DocumentTextParserTest {

    private final DocumentTextParser parser = new DocumentTextParser();

    @Test
    @DisplayName("TXT：正文原样取出")
    void parsesTxt(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("笔记.txt");
        Files.writeString(file, "第一行\n第二行", StandardCharsets.UTF_8);

        var parsed = parser.parse(file, DocumentFormat.TXT);

        assertThat(parsed.text()).contains("第一行").contains("第二行");
        assertThat(parsed.title()).isEqualTo("笔记");
    }

    @Test
    @DisplayName("Markdown：标题取第一个一级标题")
    void parsesMarkdown(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("readme.md");
        Files.writeString(file, "# 项目说明\n\n这是正文。", StandardCharsets.UTF_8);

        var parsed = parser.parse(file, DocumentFormat.MARKDOWN);

        assertThat(parsed.title()).isEqualTo("项目说明");
        assertThat(parsed.text()).contains("这是正文");
    }

    @Test
    @DisplayName("PDF：用真实 PDF 文件解析出文字")
    void parsesPdf(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("报告.pdf");
        createPdf(file, "Hello PDF");

        var parsed = parser.parse(file, DocumentFormat.PDF);

        assertThat(parsed.text()).contains("Hello PDF");
        assertThat(parsed.format()).isEqualTo(DocumentFormat.PDF);
    }

    @Test
    @DisplayName("DOCX：用真实 Word 文件解析出文字")
    void parsesDocx(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("说明.docx");
        createDocx(file, "Hello DOCX");

        var parsed = parser.parse(file, DocumentFormat.DOCX);

        assertThat(parsed.text()).contains("Hello DOCX");
        assertThat(parsed.format()).isEqualTo(DocumentFormat.DOCX);
    }

    @Test
    @DisplayName("空文件给出可读错误")
    void rejectsEmptyText(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("空.txt");
        Files.writeString(file, "   \n\n  ", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> parser.parse(file, DocumentFormat.TXT))
                .isInstanceOf(KnowledgeException.class)
                .hasMessageContaining("没有解析出文字");
    }

    @Test
    @DisplayName("损坏的 PDF 报解析失败")
    void rejectsCorruptPdf(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("坏.pdf");
        Files.write(file, "%PDF-1.4\n这不是一个完整的 PDF".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> parser.parse(file, DocumentFormat.PDF))
                .isInstanceOf(KnowledgeException.class)
                .hasMessageContaining("解析失败");
    }

    @Test
    @DisplayName("超过 50 MB 直接拒绝")
    void rejectsTooLargeFile(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("大.txt");
        try (var channel =
                java.nio.channels.FileChannel.open(
                        file, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            // 稀疏文件：只改大小，不真的写 50 MB
            channel.position(DocumentTextParser.MAX_FILE_BYTES + 1);
            channel.write(java.nio.ByteBuffer.wrap(new byte[] {1}));
        }

        assertThatThrownBy(() -> parser.parse(file, DocumentFormat.TXT))
                .isInstanceOf(KnowledgeException.class)
                .hasMessageContaining("文件太大");
    }

    private static void createPdf(Path file, String text) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(72, 720);
                content.showText(text);
                content.endText();
            }
            document.save(file.toFile());
        }
    }

    private static void createDocx(Path file, String text) throws IOException {
        try (XWPFDocument document = new XWPFDocument();
                OutputStream output = Files.newOutputStream(file)) {
            document.createParagraph().createRun().setText(text);
            document.write(output);
        }
    }
}
