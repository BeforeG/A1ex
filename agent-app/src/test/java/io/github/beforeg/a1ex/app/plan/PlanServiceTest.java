package io.github.beforeg.a1ex.app.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.langchain4j.model.chat.ChatModel;
import io.github.beforeg.a1ex.app.chat.ModelSettingsResolver;
import io.github.beforeg.a1ex.core.model.ModelProvider;
import io.github.beforeg.a1ex.core.model.ModelSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 计划生成：合法 JSON 直接用；不合法重试一次；两次都失败就报错。 */
@DisplayName("计划生成")
class PlanServiceTest {

    private ChatModel chatModel;
    private PlanService service;

    @BeforeEach
    void setUp() {
        chatModel = mock(ChatModel.class);
        ModelProvider provider = mock(ModelProvider.class);
        when(provider.chatModel(any(io.github.beforeg.a1ex.core.model.ModelSettings.class)))
                .thenReturn(chatModel);
        ModelSettingsResolver resolver = mock(ModelSettingsResolver.class);
        when(resolver.settings()).thenReturn(new ModelSettings("http://x", "sk-test", "m"));
        when(resolver.provider()).thenReturn(provider);
        service = new PlanService(resolver);
    }

    @Test
    @DisplayName("第一次就返回合法 JSON 时直接用，不重试")
    void acceptsValidPlan() {
        when(chatModel.chat(anyString()))
                .thenReturn(
                        "```json\n{\"goal\":\"整理项目笔记\",\"steps\":[\"列出文件\",\"汇总内容\",\"生成笔记\"]}\n```");

        Plan plan = service.generate("帮我整理项目笔记");

        assertThat(plan.goal()).isEqualTo("整理项目笔记");
        assertThat(plan.steps()).containsExactly("列出文件", "汇总内容", "生成笔记");
        verify(chatModel, times(1)).chat(anyString());
    }

    @Test
    @DisplayName("第一次格式无效时重试一次，第二次有效就成功")
    void retriesOnceThenSucceeds() {
        when(chatModel.chat(anyString()))
                .thenReturn("好的，我来规划一下", "{\"goal\":\"目标\",\"steps\":[\"第一步\"]}");

        Plan plan = service.generate("请求");

        assertThat(plan.steps()).containsExactly("第一步");
        verify(chatModel, times(2)).chat(anyString());
    }

    @Test
    @DisplayName("两次都无效时报错并说明已重试")
    void failsAfterTwoInvalidAttempts() {
        when(chatModel.chat(anyString())).thenReturn("[]", "不是 JSON");

        assertThatThrownBy(() -> service.generate("请求"))
                .isInstanceOf(PlanException.class)
                .hasMessageContaining("已重试一次");
        verify(chatModel, times(2)).chat(anyString());
    }

    @Test
    @DisplayName("模型调用异常也会重试一次，仍失败则报错")
    void retriesOnModelError() {
        when(chatModel.chat(anyString())).thenThrow(new RuntimeException("网络错误"));

        assertThatThrownBy(() -> service.generate("请求"))
                .isInstanceOf(PlanException.class)
                .hasMessageContaining("生成计划失败");
        verify(chatModel, times(2)).chat(anyString());
    }

    @Test
    @DisplayName("步骤为空、太多、太长或目标为空都算无效")
    void rejectsInvalidPlanShapes() {
        assertThat(PlanService.parse("{\"goal\":\"目标\",\"steps\":[]}")).isNull();
        assertThat(
                        PlanService.parse(
                                "{\"goal\":\"目标\",\"steps\":[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\",\"g\",\"h\",\"i\"]}"))
                .isNull();
        assertThat(PlanService.parse("{\"goal\":\"\",\"steps\":[\"第一步\"]}")).isNull();
        assertThat(
                        PlanService.parse(
                                "{\"goal\":\"目标\",\"steps\":[\"" + "很长的步骤".repeat(50) + "\"]}"))
                .isNull();
        assertThat(PlanService.parse("不是 JSON")).isNull();
        assertThat(PlanService.parse(null)).isNull();
    }
}
