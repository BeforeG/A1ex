package io.github.beforeg.a1ex.core.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 工具预览：确认弹窗的数据结构，以及「没有预览」的默认行为。 */
@DisplayName("工具预览")
class ToolPreviewTest {

    @Test
    @DisplayName("none() 表示没有预览")
    void noneIsEmpty() {
        assertThat(ToolPreview.none()).isEmpty();
    }

    @Test
    @DisplayName("说明不能为空")
    void rejectsBlankSummary() {
        assertThatThrownBy(() -> new ToolPreview("  ", "C:\\a.txt", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("说明不能为空");
    }

    @Test
    @DisplayName("保留目标与差异文本")
    void keepsFields() {
        ToolPreview preview = new ToolPreview("覆盖文件 a.txt", "C:\\work\\a.txt", "-旧\n+新");

        assertThat(preview.summary()).isEqualTo("覆盖文件 a.txt");
        assertThat(preview.target()).isEqualTo("C:\\work\\a.txt");
        assertThat(preview.detail()).isEqualTo("-旧\n+新");
    }

    @Test
    @DisplayName("工具默认没有预览")
    void defaultPreviewIsEmpty() {
        A1exTool tool =
                new A1exTool() {
                    @Override
                    public String name() {
                        return "no_preview";
                    }

                    @Override
                    public String description() {
                        return "没有预览的工具";
                    }

                    @Override
                    public ToolRisk risk() {
                        return ToolRisk.READ;
                    }

                    @Override
                    public ToolSpecification specification() {
                        return ToolSpecification.builder()
                                .name(name())
                                .description(description())
                                .parameters(JsonObjectSchema.builder().build())
                                .build();
                    }

                    @Override
                    public String execute(Map<String, Object> arguments) {
                        return "ok";
                    }
                };

        assertThat(tool.preview(Map.of())).isEmpty();
    }
}
