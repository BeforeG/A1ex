package io.a1ex.common.util;

import io.a1ex.common.model.ChatMessage;
import java.util.List;

/** Approximate a mixed-language prompt without loading a model-specific tokenizer. */
public final class TokenEstimator {
    private TokenEstimator() {}

    public static int estimate(String text) {
        if (text == null || text.isEmpty()) return 0;
        long quarters = 0;
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp > 0xffff) quarters += 8;
            else if (cp > 127) quarters += 4;
            else if (Character.isLetter(cp) || cp == ' ') quarters++;
            else if (Character.isDigit(cp)) quarters += 2;
            else quarters += 3;
        }
        return (int) Math.min(Integer.MAX_VALUE, (quarters + 3) / 4);
    }

    public static int estimateMessages(List<ChatMessage> messages) {
        long tokens = messages.isEmpty() ? 0 : 3;
        for (var message : messages) {
            tokens += 4L + estimate(message.content()) + estimate(message.thinking());
            if (!message.toolCalls().isEmpty()) tokens += estimate(JsonCodec.write(message.toolCalls()));
            if (!message.citations().isEmpty()) tokens += estimate(JsonCodec.write(message.citations()));
        }
        return (int) Math.min(Integer.MAX_VALUE, tokens);
    }

    public static int estimateMessages(ChatMessage... messages) {
        return estimateMessages(List.of(messages));
    }
}
