package io.github.beforeg.a1ex.infra.conversation;

/** 会话与消息读写失败。 */
public class ConversationException extends RuntimeException {

    public ConversationException(String message, Throwable cause) {
        super(message, cause);
    }
}
