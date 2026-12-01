package io.github.beforeg.a1ex.infra.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** HTML 转文本：去标签、去脚本、保留段落、解开常见转义。 */
@DisplayName("HTML 转文本")
class HtmlTextExtractorTest {

    @Test
    @DisplayName("去掉标签并保留文字")
    void stripsTags() {
        String text = HtmlTextExtractor.toText("<div><h1>标题</h1><p>正文</p></div>");

        assertThat(text).contains("标题").contains("正文").doesNotContain("<");
    }

    @Test
    @DisplayName("去掉脚本、样式与注释")
    void removesScriptsStylesComments() {
        String html =
                "<html><head><style>body{color:red}</style><script>alert('x')</script></head>"
                        + "<body><!-- 注释 -->可见文字</body></html>";

        String text = HtmlTextExtractor.toText(html);

        assertThat(text).contains("可见文字");
        assertThat(text).doesNotContain("alert").doesNotContain("color").doesNotContain("注释");
    }

    @Test
    @DisplayName("块级标签换行，行内空格合并")
    void keepsParagraphs() {
        String text = HtmlTextExtractor.toText("<p>第一段</p><p>第二段</p>");

        assertThat(text).isEqualTo("第一段\n\n第二段");
    }

    @Test
    @DisplayName("常见实体与数字实体都能解开")
    void decodesEntities() {
        String text =
                HtmlTextExtractor.toText(
                        "A&nbsp;&amp;&nbsp;B &lt;tag&gt; &#20320;&#22909; &#x4e16;");

        assertThat(text).contains("A & B <tag> 你好 世");
    }

    @Test
    @DisplayName("标题提取")
    void extractsTitle() {
        assertThat(HtmlTextExtractor.title("<title> 页面标题 </title><p>x</p>")).isEqualTo("页面标题");
        assertThat(HtmlTextExtractor.title("<p>没有标题</p>")).isEmpty();
    }

    @Test
    @DisplayName("空内容不报错")
    void handlesEmpty() {
        assertThat(HtmlTextExtractor.toText("")).isEmpty();
        assertThat(HtmlTextExtractor.toText(null)).isEmpty();
    }
}
