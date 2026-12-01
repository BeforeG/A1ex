package io.github.beforeg.a1ex.core.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("工具注册与闸门")
class ToolRegistryTest {

    private static A1exTool tool(String name, ToolRisk risk) {
        return new A1exTool() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return "测试工具 " + name;
            }

            @Override
            public ToolRisk risk() {
                return risk;
            }

            @Override
            public ToolSpecification specification() {
                return ToolSpecification.builder()
                        .name(name)
                        .description(description())
                        .parameters(JsonObjectSchema.builder().build())
                        .build();
            }

            @Override
            public String execute(Map<String, Object> arguments) {
                return "ok";
            }
        };
    }

    @Test
    @DisplayName("按名字查找，规格来自工具自己")
    void registersAndFinds() {
        ToolRegistry registry =
                new ToolRegistry(List.of(tool("a", ToolRisk.READ), tool("b", ToolRisk.WRITE)));

        assertThat(registry.find("a")).isPresent();
        assertThat(registry.find("missing")).isEmpty();
        assertThat(registry.specifications()).hasSize(2);
        assertThat(registry.specifications().getFirst().name()).isEqualTo("a");
        assertThat(registry.isEmpty()).isFalse();
        assertThat(ToolRegistry.empty().isEmpty()).isTrue();
    }

    @Test
    @DisplayName("工具名重复要报错，避免模型调用到不确定的实现")
    void rejectsDuplicateNames() {
        assertThatThrownBy(() ->
                        new ToolRegistry(
                                List.of(tool("dup", ToolRisk.READ), tool("dup", ToolRisk.WRITE))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("重复");
    }

    @Test
    @DisplayName("闸门结论：允许与拒绝")
    void gateDecisions() {
        assertThat(ToolGate.GateDecision.allow().allowed()).isTrue();
        assertThat(ToolGate.GateDecision.allow().reason()).isNull();
        assertThat(ToolGate.GateDecision.deny("没有授权的工作区").allowed()).isFalse();
        assertThat(ToolGate.GateDecision.deny("没有授权的工作区").reason()).contains("工作区");
    }

    @Test
    @DisplayName("风险等级齐全")
    void risks() {
        assertThat(ToolRisk.values())
                .containsExactly(ToolRisk.READ, ToolRisk.WRITE, ToolRisk.DELETE);
        assertThat(new ToolException("坏了").getMessage()).isEqualTo("坏了");
        assertThat(new ToolException("坏了", new RuntimeException("原因")).getCause()).hasMessage("原因");
    }
}
