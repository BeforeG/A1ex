package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.core.chat.ChatMessage;
import io.github.beforeg.a1ex.core.chat.Conversation;
import io.github.beforeg.a1ex.infra.conversation.MessageRepository;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 会话与消息的接口，需要会话 Cookie。 */
@RestController
@RequestMapping("/api/conversations")
public class ConversationController {

    private final ConversationService conversations;
    private final MessageRepository messages;

    public ConversationController(ConversationService conversations, MessageRepository messages) {
        this.conversations = conversations;
        this.messages = messages;
    }

    /** 会话列表（最近更新的在前）。 */
    @GetMapping
    public List<Conversation> list() {
        return conversations.list();
    }

    /** 新建会话。 */
    @PostMapping
    public Conversation create(@RequestBody(required = false) TitleRequest request) {
        return conversations.create(request == null ? null : request.title());
    }

    /** 单个会话。 */
    @GetMapping("/{id}")
    public Conversation get(@PathVariable String id) {
        return conversations.get(id);
    }

    /** 改标题。 */
    @PatchMapping("/{id}")
    public Conversation rename(@PathVariable String id, @RequestBody TitleRequest request) {
        return conversations.rename(id, request.title());
    }

    /** 删除会话（消息级联删除）。 */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        conversations.delete(id);
    }

    /** 会话里的全部消息。 */
    @GetMapping("/{id}/messages")
    public List<ChatMessage> messages(@PathVariable String id) {
        return conversations.messages(id);
    }

    /**
     * 只带标题的请求。
     *
     * @param title 标题，可为 {@code null}
     */
    public record TitleRequest(String title) {}
}
