package io.github.beforeg.a1ex.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SSE 事件类型")
class AgentEventTypeTest {

    @Test
    @DisplayName("线名与任务书约定一致")
    void wireNamesMatchSpec() {
        assertThat(AgentEventType.TOKEN.wireName()).isEqualTo("token");
        assertThat(AgentEventType.THINKING.wireName()).isEqualTo("thinking");
        assertThat(AgentEventType.TOOL_REQUEST.wireName()).isEqualTo("tool_request");
        assertThat(AgentEventType.APPROVAL_REQUIRED.wireName()).isEqualTo("approval_required");
        assertThat(AgentEventType.TOOL_RESULT.wireName()).isEqualTo("tool_result");
        assertThat(AgentEventType.ERROR.wireName()).isEqualTo("error");
        assertThat(AgentEventType.DONE.wireName()).isEqualTo("done");
    }

    @Test
    @DisplayName("事件类型恰好七个")
    void hasExactlySevenTypes() {
        assertThat(AgentEventType.values()).hasSize(7);
    }

    @Test
    @DisplayName("按线名往返解析")
    void parsesBackFromWireName() {
        for (AgentEventType type : AgentEventType.values()) {
            assertThat(AgentEventType.fromWire(type.wireName())).isSameAs(type);
        }
    }

    @Test
    @DisplayName("未知线名抛异常")
    void rejectsUnknownWireName() {
        assertThatThrownBy(() -> AgentEventType.fromWire("unknown"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unknown");
    }

    @Test
    @DisplayName("空线名抛异常")
    void rejectsNullWireName() {
        assertThatThrownBy(() -> AgentEventType.fromWire(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("null");
    }
}
