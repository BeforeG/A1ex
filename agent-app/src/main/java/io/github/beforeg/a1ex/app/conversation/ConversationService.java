package io.github.beforeg.a1ex.app.conversation;

import io.github.beforeg.a1ex.core.chat.ChatMessage;
import io.github.beforeg.a1ex.core.chat.Conversation;
import io.github.beforeg.a1ex.core.chat.MessageRole;
import io.github.beforeg.a1ex.infra.conversation.ConversationRepository;
import io.github.beforeg.a1ex.infra.conversation.MessageRepository;
import java.util.List;
import org.springframework.stereotype.Service;

/** 会话与消息的业务逻辑。 */
@Service
public class ConversationService {

    /** 自动生成的标题最多取这么多个字。 */
    private static final int TITLE_MAX_LENGTH = 30;

    private final ConversationRepository conversations;
    private final MessageRepository messages;

    public ConversationService(ConversationRepository conversations, MessageRepository messages) {
        this.conversations = conversations;
        this.messages = messages;
    }

    public List<Conversation> list() {
        return conversations.list();
    }

    public Conversation create(String title) {
        return conversations.create(title);
    }

    public Conversation get(String id) {
        return conversations
                .find(id)
                .orElseThrow(() -> new IllegalArgumentException("会话不存在：" + id));
    }

    public Conversation rename(String id, String title) {
        return conversations
                .rename(id, title)
                .orElseThrow(() -> new IllegalArgumentException("会话不存在：" + id));
    }

    public void delete(String id) {
        if (!conversations.delete(id)) {
            throw new IllegalArgumentException("会话不存在：" + id);
        }
    }

    public List<ChatMessage> messages(String conversationId) {
        get(conversationId);
        return messages.listByConversation(conversationId);
    }

    /**
     * 追加一条用户消息；会话标题还是「新对话」时自动用消息开头当标题。
     *
     * @return 落库后的消息
     */
    public ChatMessage appendUserMessage(String conversationId, String content) {
        Conversation conversation = get(conversationId);
        if ("新对话".equals(conversation.title())) {
            conversations.rename(conversationId, titleFrom(content));
        }
        conversations.touch(conversationId);
        return messages.append(conversationId, MessageRole.USER, content, null, null, "complete");
    }

    private static String titleFrom(String content) {
        String singleLine = content == null ? "" : content.strip().replaceAll("\\s+", " ");
        if (singleLine.isEmpty()) {
            return "新对话";
        }
        return singleLine.length() <= TITLE_MAX_LENGTH
                ? singleLine
                : singleLine.substring(0, TITLE_MAX_LENGTH) + "…";
    }
}
