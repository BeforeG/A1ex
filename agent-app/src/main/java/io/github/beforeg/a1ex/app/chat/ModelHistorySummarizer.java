package io.github.beforeg.a1ex.app.chat;

import dev.langchain4j.model.chat.ChatModel;
import io.github.beforeg.a1ex.core.chat.ChatMessage;
import io.github.beforeg.a1ex.core.context.HistorySummarizer;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 用非流式模型给被裁掉的历史生成摘要。
 *
 * <p>摘要失败不影响对话：返回 {@code null}，调用方就不插入摘要消息。
 */
public class ModelHistorySummarizer implements HistorySummarizer {

    private static final Logger log = LoggerFactory.getLogger(ModelHistorySummarizer.class);

    /** 摘要长度上限。 */
    private static final int MAX_SUMMARY_CHARS = 200;

    private final ChatModel chatModel;

    public ModelHistorySummarizer(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    @Override
    public String summarize(List<ChatMessage> dropped) {
        String transcript = transcript(dropped);
        String prompt =
                """
                下面是一段对话的较早部分。请用不超过 200 字总结要点，保留结论、用户偏好与未完成的事项。
                只输出摘要正文，不要加任何前缀。

                ---
                """
                        + transcript;
        try {
            String summary = chatModel.chat(prompt);
            if (summary == null || summary.isBlank()) {
                return null;
            }
            String trimmed = summary.strip();
            return trimmed.length() <= MAX_SUMMARY_CHARS
                    ? trimmed
                    : trimmed.substring(0, MAX_SUMMARY_CHARS) + "…";
        } catch (RuntimeException e) {
            log.warn("生成对话摘要失败，本次不插入摘要：{}", e.getMessage());
            return null;
        }
    }

    private static String transcript(List<ChatMessage> dropped) {
        StringBuilder builder = new StringBuilder();
        for (ChatMessage message : dropped) {
            if (message.role() == io.github.beforeg.a1ex.core.chat.MessageRole.SYSTEM) {
                continue;
            }
            builder.append(message.role().dbValue()).append("：");
            String content = message.content() == null ? "" : message.content();
            builder.append(content.length() <= 400 ? content : content.substring(0, 400) + "…");
            builder.append('\n');
        }
        return builder.toString();
    }
}
