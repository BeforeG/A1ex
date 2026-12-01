package io.github.beforeg.a1ex.app.tool;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("工具确认")
class ToolApprovalServiceTest {

    @Test
    @DisplayName("允许一次后 future 完成，重复确认返回未生效")
    void resolvesOnce() {
        ToolApprovalService service = new ToolApprovalService();
        var request = service.request("c1", "write_file", "{\"path\":\"a.txt\"}");

        assertThat(service.resolve(request.requestId(), true)).isTrue();
        assertThat(request.decision().join()).isTrue();
        // 重复点击不应再生效，工具不会被第二次执行
        assertThat(service.resolve(request.requestId(), true)).isFalse();
    }

    @Test
    @DisplayName("拒绝时 future 完成为 false")
    void rejects() {
        ToolApprovalService service = new ToolApprovalService();
        var request = service.request("c1", "delete_file", "{}");

        assertThat(service.resolve(request.requestId(), false)).isTrue();
        assertThat(request.decision().join()).isFalse();
        assertThat(service.hasPending(request.requestId())).isFalse();
    }

    @Test
    @DisplayName("未知 requestId 返回未生效")
    void unknownRequest() {
        assertThat(new ToolApprovalService().resolve("nope", true)).isFalse();
    }

    @Test
    @DisplayName("停止生成时把该会话的等待确认全部按拒绝处理")
    void cancelsAllForConversation() {
        ToolApprovalService service = new ToolApprovalService();
        var first = service.request("c1", "write_file", "{}");
        var second = service.request("c1", "write_file", "{}");
        var other = service.request("c2", "write_file", "{}");

        int cancelled = service.cancelAll("c1");

        assertThat(cancelled).isEqualTo(2);
        assertThat(first.decision().join()).isFalse();
        assertThat(second.decision().join()).isFalse();
        assertThat(service.hasPending(other.requestId())).isTrue();
        service.resolve(other.requestId(), false);
    }

    @Test
    @DisplayName("等待已完成的请求立刻返回结果")
    void awaitReturnsDecision() {
        ToolApprovalService service = new ToolApprovalService();
        var request = service.request("c1", "write_file", "{}");
        service.resolve(request.requestId(), true);

        assertThat(service.await(request)).isTrue();
    }
}
