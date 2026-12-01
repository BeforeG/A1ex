package io.github.beforeg.a1ex.core.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("模型设置与能力")
class ModelSettingsTest {

    @Test
    @DisplayName("规范化：去空白、去掉地址结尾的斜杠")
    void normalizes() {
        ModelSettings settings =
                new ModelSettings(" https://api.deepseek.com/// ", " sk-x ", " deepseek-flash ");

        ModelSettings normalized = settings.normalized();

        assertThat(normalized.baseUrl()).isEqualTo("https://api.deepseek.com");
        assertThat(normalized.apiKey()).isEqualTo("sk-x");
        assertThat(normalized.modelName()).isEqualTo("deepseek-flash");
    }

    @Test
    @DisplayName("规范化：只有主机名时不把地址删成空")
    void keepsRootSlash() {
        assertThat(new ModelSettings("/", "k", "m").normalized().baseUrl()).isEqualTo("/");
    }

    @Test
    @DisplayName("三个字段都不允许为 null")
    void rejectsNulls() {
        assertThatThrownBy(() -> new ModelSettings(null, "k", "m"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ModelSettings("u", null, "m"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ModelSettings("u", "k", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("能力标记是值对象")
    void capabilitiesAreValueObject() {
        ModelCapabilities capabilities = new ModelCapabilities(true, true, true, 131_072);

        assertThat(capabilities.tools()).isTrue();
        assertThat(capabilities.images()).isTrue();
        assertThat(capabilities.thinking()).isTrue();
        assertThat(capabilities.contextWindowTokens()).isEqualTo(131_072);
        assertThat(capabilities).isEqualTo(new ModelCapabilities(true, true, true, 131_072));
    }
}
