package io.github.beforeg.a1ex.infra.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 切块：每块不超过 400 字，按段落与句子边界切，不产生空块。 */
@DisplayName("文本切块")
class TextChunkerTest {

    private final TextChunker chunker = new TextChunker();

    @Test
    @DisplayName("短段落合并成一块，顺序不变")
    void mergesSmallParagraphs() {
        var chunks = chunker.chunk("第一段\n\n第二段\n\n第三段");

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0)).contains("第一段").contains("第二段").contains("第三段");
    }

    @Test
    @DisplayName("每块都不超过 400 字")
    void keepsChunkSize() {
        String text = ("这是一段用来测试切块的长文字，".repeat(10)) + "\n\n" + ("第二段内容。".repeat(50));

        var chunks = chunker.chunk(text);

        assertThat(chunks).isNotEmpty();
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.length()).isLessThanOrEqualTo(400));
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk).isNotBlank());
    }

    @Test
    @DisplayName("没有标点的长文本按 400 字硬切")
    void hardSplitsLongBlock() {
        String text = "字".repeat(1000);

        var chunks = chunker.chunk(text);

        assertThat(chunks).hasSize(3);
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.length()).isLessThanOrEqualTo(400));
        assertThat(String.join("", chunks)).isEqualTo(text);
    }

    @Test
    @DisplayName("空内容不产生切块")
    void handlesBlank() {
        assertThat(chunker.chunk(null)).isEmpty();
        assertThat(chunker.chunk("  \n\n ")).isEmpty();
    }

    @Test
    @DisplayName("Windows 换行也能正确分段")
    void handlesWindowsLineEndings() {
        assertThat(chunker.chunk("第一段\r\n\r\n第二段")).hasSize(1);
    }
}
