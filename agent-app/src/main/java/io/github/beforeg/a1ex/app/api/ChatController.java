package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.chat.ChatService;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 聊天接口：SSE 流式输出与停止生成。 */
@RestController
@RequestMapping("/api/conversations/{id}/chat")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    /**
     * 发送一条消息并流式返回回答。
     *
     * <p>事件类型：{@code thinking}、{@code token}、{@code error}、{@code done}（M3 会再加工具相关事件）。
     */
    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter send(@PathVariable String id, @RequestBody ChatRequest request) {
        return chatService.stream(id, request.content());
    }

    /** 停止生成。已经生成的部分会保存下来并标记为 partial。 */
    @PostMapping("/stop")
    public Map<String, Boolean> stop(@PathVariable String id) {
        return Map.of("stopped", chatService.stop(id));
    }

    /** 是否正在生成。 */
    @org.springframework.web.bind.annotation.GetMapping("/status")
    public Map<String, Boolean> status(@PathVariable String id) {
        return Map.of("running", chatService.isRunning(id));
    }

    /**
     * 发送消息的请求体。
     *
     * @param content 用户消息
     */
    public record ChatRequest(String content) {}
}
