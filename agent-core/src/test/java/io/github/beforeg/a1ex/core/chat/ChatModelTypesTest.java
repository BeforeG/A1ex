package io.github.beforeg.a1ex.core.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("会话领域模型")
class ChatModelTypesTest {

    @Test
    @DisplayName("角色与数据库值互相转换")
    void roleDbValues() {
        assertThat(MessageRole.USER.dbValue()).isEqualTo("user");
        assertThat(MessageRole.ASSISTANT.dbValue()).isEqualTo("assistant");
        assertThat(MessageRole.SYSTEM.dbValue()).isEqualTo("system");
        assertThat(MessageRole.TOOL.dbValue()).isEqualTo("tool");

        for (MessageRole role : MessageRole.values()) {
            assertThat(MessageRole.fromDb(role.dbValue())).isSameAs(role);
        }
    }

    @Test
    @DisplayName("未知的数据库值要报错，不能默默当成用户消息")
    void rejectsUnknownRole() {
        assertThatThrownBy(() -> MessageRole.fromDb("admin"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("只有用户与助手消息直接展示给用户")
    void userVisibleRoles() {
        assertThat(MessageRole.USER.isUserVisible()).isTrue();
        assertThat(MessageRole.ASSISTANT.isUserVisible()).isTrue();
        assertThat(MessageRole.SYSTEM.isUserVisible()).isFalse();
        assertThat(MessageRole.TOOL.isUserVisible()).isFalse();
    }

    @Test
    @DisplayName("会话与消息是值对象")
    void recordsAreValueObjects() {
        Conversation conversation =
                new Conversation("c1", "标题", "2026-12-01T10:00:00Z", "2026-12-01T10:00:00Z");
        ChatMessage message =
                new ChatMessage(
                        "m1",
                        "c1",
                        1,
                        MessageRole.USER,
                        "你好",
                        null,
                        null,
                        "complete",
                        "2026-12-01T10:00:00Z");

        assertThat(conversation)
                .isEqualTo(
                        new Conversation(
                                "c1", "标题", "2026-12-01T10:00:00Z", "2026-12-01T10:00:00Z"));
        assertThat(message.role()).isEqualTo(MessageRole.USER);
        assertThat(message.content()).isEqualTo("你好");
        assertThat(message.thinking()).isNull();
        assertThat(message.toolCalls()).isNull();
        assertThat(message.status()).isEqualTo("complete");
        assertThat(message.seq()).isEqualTo(1);
    }
}
