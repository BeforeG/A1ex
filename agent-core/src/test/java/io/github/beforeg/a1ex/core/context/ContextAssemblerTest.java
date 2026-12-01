package io.github.beforeg.a1ex.core.context;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.beforeg.a1ex.core.chat.ChatMessage;
import io.github.beforeg.a1ex.core.chat.MessageRole;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("上下文预算")
class ContextAssemblerTest {

    private static ChatMessage message(int seq, MessageRole role, String content) {
        return new ChatMessage(
                "m" + seq,
                "c1",
                seq,
                role,
                content,
                null,
                null,
                "complete",
                "2026-12-01T10:00:00Z");
    }

    private static List<ChatMessage> history(int count, String padding) {
        List<ChatMessage> messages = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            messages.add(
                    message(
                            i + 1,
                            i % 2 == 0 ? MessageRole.USER : MessageRole.ASSISTANT,
                            "问题" + i + padding));
        }
        return messages;
    }

    @Test
    @DisplayName("预算够时原样返回")
    void keepsEverythingWhenFits() {
        List<ChatMessage> messages = history(4, "");

        List<ChatMessage> assembled = new ContextAssembler(10_000).assemble(messages, null);

        assertThat(assembled).hasSize(4);
        assertThat(assembled.getFirst().content()).isEqualTo("问题0");
    }

    @Test
    @DisplayName("超预算时保留最近的消息，丢掉最早的")
    void dropsOldest() {
        List<ChatMessage> messages = history(20, "这是一段用来占预算的比较长的文字内容".repeat(10));

        List<ChatMessage> assembled = new ContextAssembler(500).assemble(messages, null);

        assertThat(assembled).isNotEmpty();
        assertThat(assembled).hasSizeLessThan(messages.size());
        String lastKept = assembled.getLast().content();
        assertThat(lastKept).contains("问题19");
        int totalTokens =
                assembled.stream().mapToInt(m -> TokenEstimator.estimate(m.content())).sum();
        assertThat(totalTokens).isLessThanOrEqualTo(500);
    }

    @Test
    @DisplayName("工具结果不会和前面的助手消息拆开")
    void keepsToolPairsTogether() {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(message(1, MessageRole.USER, "帮我看看文件"));
        messages.add(message(2, MessageRole.ASSISTANT, "好的，我读一下"));
        messages.add(message(3, MessageRole.TOOL, "[工具结果] 文件内容".repeat(20)));
        messages.add(message(4, MessageRole.USER, "谢谢"));

        List<ChatMessage> assembled = new ContextAssembler(120).assemble(messages, null);

        // 要么 2+3 都在，要么都不在
        boolean hasAssistant = assembled.stream().anyMatch(m -> m.seq() == 2);
        boolean hasTool = assembled.stream().anyMatch(m -> m.seq() == 3);
        assertThat(hasAssistant).isEqualTo(hasTool);
        assertThat(assembled.getLast().content()).isEqualTo("谢谢");
    }

    @Test
    @DisplayName("单条消息超预算时截断并标记")
    void truncatesOversizedMessage() {
        List<ChatMessage> messages = List.of(message(1, MessageRole.USER, "很长的内容".repeat(2000)));

        List<ChatMessage> assembled = new ContextAssembler(100).assemble(messages, null);

        assertThat(assembled).hasSize(1);
        assertThat(assembled.getFirst().content()).endsWith(ContextAssembler.TRUNCATED_MARKER);
        assertThat(TokenEstimator.estimate(assembled.getFirst().content()))
                .isLessThanOrEqualTo(100);
    }

    @Test
    @DisplayName("有摘要器时把丢掉的历史压成一条系统消息")
    void insertsSummary() {
        List<ChatMessage> messages = history(20, "占预算的文字".repeat(20));
        List<ChatMessage> droppedSeen = new ArrayList<>();

        List<ChatMessage> assembled =
                new ContextAssembler(400)
                        .assemble(
                                messages,
                                dropped -> {
                                    droppedSeen.addAll(dropped);
                                    return "用户讨论了 A 与 B";
                                });

        assertThat(droppedSeen).isNotEmpty();
        assertThat(assembled.getFirst().role()).isEqualTo(MessageRole.SYSTEM);
        assertThat(assembled.getFirst().content())
                .startsWith(ContextAssembler.SUMMARY_PREFIX)
                .contains("用户讨论了 A 与 B");
    }

    @Test
    @DisplayName("摘要器返回空时不插入摘要")
    void skipsEmptySummary() {
        List<ChatMessage> messages = history(20, "占预算的文字".repeat(20));

        List<ChatMessage> assembled = new ContextAssembler(400).assemble(messages, dropped -> "  ");

        assertThat(assembled.stream().noneMatch(m -> m.role() == MessageRole.SYSTEM)).isTrue();
    }

    @Test
    @DisplayName("空历史返回空列表；预算必须为正")
    void edgeCases() {
        assertThat(new ContextAssembler(100).assemble(List.of(), null)).isEmpty();
        assertThat(new ContextAssembler(100).assemble(null, null)).isEmpty();
        assertThatThrownBy(() -> new ContextAssembler(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("预算");
    }

    @Test
    @DisplayName("token 估算：中文一个字算一个，英文按 4 个字符一个")
    void tokenEstimate() {
        assertThat(TokenEstimator.estimate(null)).isZero();
        assertThat(TokenEstimator.estimate("")).isZero();
        assertThat(TokenEstimator.estimate("你好世界")).isBetween(4, 6);
        assertThat(TokenEstimator.estimate("abcdefgh")).isBetween(2, 4);
        assertThat(TokenEstimator.estimate("a".repeat(400))).isGreaterThan(100);
    }
}
