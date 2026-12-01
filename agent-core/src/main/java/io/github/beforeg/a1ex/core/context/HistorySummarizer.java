package io.github.beforeg.a1ex.core.context;

import io.github.beforeg.a1ex.core.chat.ChatMessage;
import java.util.List;

/** 把被裁掉的历史压成一段摘要。实现里可以调用模型，也可以直接返回 {@code null} 表示不摘要。 */
@FunctionalInterface
public interface HistorySummarizer {

    /**
     * 生成摘要。
     *
     * @param dropped 被裁掉的历史（时间正序）
     * @return 摘要文字；返回 {@code null} 或空白表示放弃摘要
     */
    String summarize(List<ChatMessage> dropped);
}
