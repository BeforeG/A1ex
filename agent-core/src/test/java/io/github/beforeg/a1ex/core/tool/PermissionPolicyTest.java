package io.github.beforeg.a1ex.core.tool;

import static org.assertj.core.api.Assertions.assertThat;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("权限策略")
class PermissionPolicyTest {

    private static A1exTool tool(ToolRisk risk) {
        return new A1exTool() {
            @Override
            public String name() {
                return "t";
            }

            @Override
            public String description() {
                return "测试";
            }

            @Override
            public ToolRisk risk() {
                return risk;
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
                return "";
            }
        };
    }

    @Test
    @DisplayName("只读工具直接放行")
    void readIsAllowed() {
        var decision = new PermissionPolicy().decide(tool(ToolRisk.READ));

        assertThat(decision.allowed()).isTrue();
        assertThat(decision.needsConfirmation()).isFalse();
    }

    @Test
    @DisplayName("写与删除要确认")
    void writesNeedConfirmation() {
        assertThat(new PermissionPolicy().decide(tool(ToolRisk.WRITE)).needsConfirmation())
                .isTrue();
        assertThat(new PermissionPolicy().decide(tool(ToolRisk.DELETE)).needsConfirmation())
                .isTrue();
    }

    @Test
    @DisplayName("打开自动放行时写操作也直接执行（无人值守场景要慎用）")
    void autoApproveWrites() {
        var decision = new PermissionPolicy(true).decide(tool(ToolRisk.WRITE));

        assertThat(decision.allowed()).isTrue();
        assertThat(decision.needsConfirmation()).isFalse();
    }
}
