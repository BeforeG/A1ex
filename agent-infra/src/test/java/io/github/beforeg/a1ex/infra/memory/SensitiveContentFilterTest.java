package io.github.beforeg.a1ex.infra.memory;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 敏感内容过滤：密钥、密码、身份证、银行卡、手机号整条丢弃。 */
@DisplayName("敏感内容过滤")
class SensitiveContentFilterTest {

    @Test
    @DisplayName("普通偏好和事实不算敏感")
    void allowsNormalContent() {
        assertThat(SensitiveContentFilter.isSensitive("用户喜欢简洁的回答")).isFalse();
        assertThat(SensitiveContentFilter.isSensitive("用户在做 Java 项目")).isFalse();
        assertThat(SensitiveContentFilter.isSensitive("用户的工作目录是 D 盘的项目文件夹")).isFalse();
        assertThat(SensitiveContentFilter.isSensitive(null)).isFalse();
        assertThat(SensitiveContentFilter.isSensitive("  ")).isFalse();
    }

    @Test
    @DisplayName("常见密钥形态被拦下")
    void blocksTokens() {
        assertThat(SensitiveContentFilter.isSensitive("我的 key 是 sk-abcdefghijklmnop1234")).isTrue();
        assertThat(
                        SensitiveContentFilter.isSensitive(
                                "token: ghp_abcdefghijklmnopqrstuvwxyz0123456789"))
                .isTrue();
        assertThat(SensitiveContentFilter.isSensitive("AIzaSyA1234567890abcdefghijklmnopqrstu"))
                .isTrue();
        assertThat(
                        SensitiveContentFilter.isSensitive(
                                "Authorization: Bearer abcdefghijklmnop123456"))
                .isTrue();
    }

    @Test
    @DisplayName("密码、身份证、银行卡、手机号被拦下")
    void blocksPersonalSecrets() {
        assertThat(SensitiveContentFilter.isSensitive("数据库 password = hunter2xyz")).isTrue();
        assertThat(SensitiveContentFilter.isSensitive("密码是 abc12345")).isTrue();
        assertThat(SensitiveContentFilter.isSensitive("身份证号 110101199001011234")).isTrue();
        assertThat(SensitiveContentFilter.isSensitive("卡号 6222021234567890123")).isTrue();
        assertThat(SensitiveContentFilter.isSensitive("手机号 13812345678")).isTrue();
    }
}
