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
     * <p>事件类型：{@code thinking}、{@code token}、{@code error}、{@code done}；工具与计划另有事件。 {@code
     * plan=true} 时先出计划、等用户确认后再分步执行。
     */
    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter send(@PathVariable String id, @RequestBody ChatRequest request) {
        return chatService.stream(id, request.content(), Boolean.TRUE.equals(request.plan()));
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
     * @param plan 是否用计划模式（先出计划、确认后执行）；老前端不传时为 {@code null}
     */
    public record ChatRequest(String content, Boolean plan) {}
}
