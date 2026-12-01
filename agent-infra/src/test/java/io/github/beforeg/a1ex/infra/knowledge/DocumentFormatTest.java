package io.github.beforeg.a1ex.infra.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 按扩展名判断格式。 */
@DisplayName("文档格式")
class DocumentFormatTest {

    @Test
    @DisplayName("四种支持的扩展名")
    void recognisesSupportedExtensions() {
        assertThat(DocumentFormat.fromFileName("笔记.txt")).contains(DocumentFormat.TXT);
        assertThat(DocumentFormat.fromFileName("README.md")).contains(DocumentFormat.MARKDOWN);
        assertThat(DocumentFormat.fromFileName("报告.PDF")).contains(DocumentFormat.PDF);
        assertThat(DocumentFormat.fromFileName("说明.docx")).contains(DocumentFormat.DOCX);
    }

    @Test
    @DisplayName("不支持的扩展名与没有扩展名返回空")
    void rejectsOtherExtensions() {
        assertThat(DocumentFormat.fromFileName("a.exe")).isEmpty();
        assertThat(DocumentFormat.fromFileName("a.png")).isEmpty();
        assertThat(DocumentFormat.fromFileName("没有扩展名")).isEmpty();
        assertThat(DocumentFormat.fromFileName(null)).isEmpty();
    }
}
