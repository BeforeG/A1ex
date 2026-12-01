package io.github.beforeg.a1ex.core.context;

import io.github.beforeg.a1ex.core.chat.ChatMessage;
import java.util.ArrayList;
import java.util.List;

/**
 * 把历史消息裁剪到上下文预算内。
 *
 * <p>规则：
 *
 * <ul>
 *   <li>从最新往旧保留，超预算就丢最早的整轮
 *   <li>工具结果（TOOL）必须和它前面的助手消息一起保留或一起丢弃，不能拆散
 *   <li>单条消息本身超预算时截断内容并加标记，而不是整条丢掉
 *   <li>有摘要器时，被丢掉的历史压成一条系统消息放在最前面
 * </ul>
 */
public final class ContextAssembler {

    /** 单条超长消息被截断时加在末尾的标记。 */
    public static final String TRUNCATED_MARKER = "……（此处内容因过长被截断）";

    /** 摘要消息的前缀。 */
    public static final String SUMMARY_PREFIX = "（较早对话的摘要）";

    /** 给摘要器留的最小预算比例。 */
    private final int maxTokens;

    public ContextAssembler(int maxTokens) {
        if (maxTokens <= 0) {
            throw new IllegalArgumentException("上下文预算必须大于 0");
        }
        this.maxTokens = maxTokens;
    }

    /**
     * 组装历史。
     *
     * @param history 按时间正序的历史消息
     * @param summarizer 摘要器，可为 {@code null}
     * @return 放得进预算的消息（仍是时间正序）
     */
    public List<ChatMessage> assemble(List<ChatMessage> history, HistorySummarizer summarizer) {
        if (history == null || history.isEmpty()) {
            return List.of();
        }
        int budget = maxTokens;
        List<ChatMessage> kept = new ArrayList<>();
        int index = history.size() - 1;
        while (index >= 0) {
            List<ChatMessage> unit = nextUnit(history, index);
            int unitTokens = unit.stream().mapToInt(ContextAssembler::tokensOf).sum();
            if (unitTokens > budget - tokensOf(kept)) {
                if (kept.isEmpty()) {
                    kept.addAll(truncate(unit, budget));
                }
                break;
            }
            kept.addAll(0, unit);
            index -= unit.size();
        }
        List<ChatMessage> dropped = history.subList(0, Math.max(0, history.size() - kept.size()));
        if (dropped.isEmpty() || summarizer == null) {
            return List.copyOf(kept);
        }
        String summary = summarizer.summarize(List.copyOf(dropped));
        if (summary == null || summary.isBlank()) {
            return List.copyOf(kept);
        }
        List<ChatMessage> result = new ArrayList<>();
        result.add(summaryMessage(kept.getFirst(), summary));
        result.addAll(kept);
        return List.copyOf(result);
    }

    /** 一个不可拆分的单位：工具结果要带上它前面的助手消息。 */
    private static List<ChatMessage> nextUnit(List<ChatMessage> history, int index) {
        ChatMessage message = history.get(index);
        if (message.role() == io.github.beforeg.a1ex.core.chat.MessageRole.TOOL && index > 0) {
            return List.of(history.get(index - 1), message);
        }
        return List.of(message);
    }

    private List<ChatMessage> truncate(List<ChatMessage> unit, int budget) {
        List<ChatMessage> result = new ArrayList<>();
        for (ChatMessage message : unit) {
            String content = message.content();
            int allowed = Math.max(1, budget / Math.max(1, unit.size()));
            if (TokenEstimator.estimate(content) <= allowed) {
                result.add(message);
                continue;
            }
            // 按估算比例截断，再逐步缩小，保证结果一定在预算内
            int keepChars =
                    Math.max(
                            1,
                            (int)
                                    (content.length()
                                            * ((double) allowed
                                                    / TokenEstimator.estimate(content))));
            String truncated =
                    content.substring(0, Math.min(content.length(), keepChars)) + TRUNCATED_MARKER;
            while (TokenEstimator.estimate(truncated) > allowed && keepChars > 1) {
                keepChars = keepChars / 2;
                truncated = content.substring(0, keepChars) + TRUNCATED_MARKER;
            }
            result.add(
                    new ChatMessage(
                            message.id(),
                            message.conversationId(),
                            message.seq(),
                            message.role(),
                            truncated,
                            message.thinking(),
                            message.toolCalls(),
                            "partial",
                            message.createdAt()));
        }
        return result;
    }

    private static int tokensOf(ChatMessage message) {
        return TokenEstimator.estimate(message.content())
                + TokenEstimator.estimate(message.thinking());
    }

    private static int tokensOf(List<ChatMessage> messages) {
        return messages.stream().mapToInt(ContextAssembler::tokensOf).sum();
    }

    private static ChatMessage summaryMessage(ChatMessage template, String summary) {
        return new ChatMessage(
                "summary-" + template.id(),
                template.conversationId(),
                0,
                io.github.beforeg.a1ex.core.chat.MessageRole.SYSTEM,
                SUMMARY_PREFIX + summary,
                null,
                null,
                "complete",
                template.createdAt());
    }
}
