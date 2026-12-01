package io.github.beforeg.a1ex.app.chat;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.PartialThinking;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.core.chat.MessageRole;
import io.github.beforeg.a1ex.core.context.ContextAssembler;
import io.github.beforeg.a1ex.core.context.HistorySummarizer;
import io.github.beforeg.a1ex.infra.conversation.MessageRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 流式对话。
 *
 * <p>一次对话的生命周期：保存用户消息 → 组装历史 → 流式调用模型（把思考与正文增量推给前端）→ 保存助手消息 → 发 {@code
 * done}。中途用户点停止、前端断连或出错，都会把已生成的部分保存下来并标记为 {@code partial}。
 *
 * <p>限流重试只在这种情况下做：模型在吐出第一个 token 之前就失败了（429/5xx）。已经流出去的内容不重试，否则前端会 看到重复文字。
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    /** 上下文里最多带多少条历史消息（更精细的裁剪在 M2-4）。 */
    /** 历史超过这么多条才生成摘要，避免每次请求都多花一次模型调用。 */
    private static final int SUMMARY_THRESHOLD = 30;

    /** 首次响应最多等多久。 */
    private static final long RESPONSE_TIMEOUT_MINUTES = 5;

    /** 最多尝试次数（含第一次）。 */
    private static final int MAX_ATTEMPTS = 3;

    private final ConversationService conversations;
    private final MessageRepository messages;
    private final ModelSettingsResolver resolver;
    private final Map<String, ChatRun> runs = new ConcurrentHashMap<>();

    public ChatService(
            ConversationService conversations,
            MessageRepository messages,
            ModelSettingsResolver resolver) {
        this.conversations = conversations;
        this.messages = messages;
        this.resolver = resolver;
    }

    /**
     * 开始一次流式回答。
     *
     * @param conversationId 会话 id
     * @param content 用户消息
     * @return SSE 连接
     */
    public SseEmitter stream(String conversationId, String content) {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("消息不能为空");
        }
        conversations.get(conversationId);
        conversations.appendUserMessage(conversationId, content);

        SseEmitter emitter = new SseEmitter(0L);
        ChatRun run = new ChatRun(conversationId, emitter);
        runs.put(conversationId, run);
        emitter.onCompletion(() -> runs.remove(conversationId, run));
        emitter.onTimeout(() -> {
            run.cancel();
            runs.remove(conversationId, run);
        });
        Thread.ofVirtual().name("chat-" + conversationId).start(() -> run(run));
        return emitter;
    }

    /**
     * 停止某个会话正在进行的回答。
     *
     * @return 有正在进行的回答并已请求停止时返回 {@code true}
     */
    public boolean stop(String conversationId) {
        ChatRun run = runs.get(conversationId);
        if (run == null) {
            return false;
        }
        run.cancel();
        return true;
    }

    /** 是否正在生成。 */
    public boolean isRunning(String conversationId) {
        return runs.containsKey(conversationId);
    }

    private void run(ChatRun run) {
        StringBuilder content = new StringBuilder();
        StringBuilder thinking = new StringBuilder();
        AtomicBoolean produced = new AtomicBoolean(false);
        try {
            var settings = resolver.settings();
            StreamingChatModel model = resolver.provider().streamingChatModel(settings);
            List<io.github.beforeg.a1ex.core.chat.ChatMessage> history =
                    messages.listByConversation(run.conversationId);
            // 给模型回复留 1/4 的窗口；历史很长时才生成摘要（每次请求都摘要太贵）
            int contextBudget =
                    Math.max(500, (int) (resolver.capabilities().contextWindowTokens() * 0.75));
            HistorySummarizer summarizer =
                    history.size() > SUMMARY_THRESHOLD
                            ? new ModelHistorySummarizer(resolver.provider().chatModel(settings))
                            : null;
            List<io.github.beforeg.a1ex.core.chat.ChatMessage> context =
                    new ContextAssembler(contextBudget).assemble(history, summarizer);
            ChatRequest request = ChatRequest.builder().messages(toLangChain4j(context)).build();

            Throwable failure = null;
            for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
                CountDownLatch finished = new CountDownLatch(1);
                AtomicReference<Throwable> error = new AtomicReference<>();
                try {
                    model.chat(
                            request,
                            new StreamingChatResponseHandler() {
                                @Override
                                public void onPartialThinking(PartialThinking partialThinking) {
                                    if (run.cancelled()) {
                                        return;
                                    }
                                    thinking.append(partialThinking.text());
                                    send(run, "thinking", Map.of("text", partialThinking.text()));
                                }

                                @Override
                                public void onPartialResponse(String partialResponse) {
                                    if (run.cancelled()) {
                                        return;
                                    }
                                    produced.set(true);
                                    content.append(partialResponse);
                                    send(run, "token", Map.of("text", partialResponse));
                                }

                                @Override
                                public void onCompleteResponse(ChatResponse completeResponse) {
                                    finished.countDown();
                                }

                                @Override
                                public void onError(Throwable throwable) {
                                    error.set(throwable);
                                    finished.countDown();
                                }
                            });
                } catch (RuntimeException syncError) {
                    // 429/401 这类错误会在这里同步抛出，而不是走 onError
                    error.set(syncError);
                    finished.countDown();
                }

                if (!finished.await(RESPONSE_TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                    failure = new IllegalStateException("模型长时间没有响应");
                    break;
                }
                Throwable error1 = error.get();
                if (error1 == null) {
                    failure = null;
                    break;
                }
                failure = error1;
                if (run.cancelled()) {
                    break;
                }
                log.warn(
                        "模型调用失败（第 {} 次）：{} {}",
                        attempt,
                        error1.getClass().getName(),
                        error1.getMessage());
                if (produced.get() || !isRetryable(error1) || attempt == MAX_ATTEMPTS) {
                    break;
                }
                long backoffMillis = 500L * attempt;
                log.warn("模型调用失败，{} 毫秒后重试（第 {} 次）：{}", backoffMillis, attempt, error1.getMessage());
                Thread.sleep(backoffMillis);
            }

            boolean cancelled = run.cancelled();
            String status = cancelled ? "partial" : failure == null ? "complete" : "partial";
            var saved =
                    messages.append(
                            run.conversationId,
                            MessageRole.ASSISTANT,
                            content.toString(),
                            thinking.isEmpty() ? null : thinking.toString(),
                            null,
                            status);
            if (failure != null) {
                send(
                        run,
                        "error",
                        Map.of("message", describe(failure), "retryable", isRetryable(failure)));
            }
            send(
                    run,
                    "done",
                    Map.of(
                            "messageId", saved.id(),
                            "status", status,
                            "cancelled", cancelled));
        } catch (RuntimeException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("对话中断：{}", e.getMessage());
            if (!content.isEmpty() || !thinking.isEmpty()) {
                messages.append(
                        run.conversationId,
                        MessageRole.ASSISTANT,
                        content.toString(),
                        thinking.isEmpty() ? null : thinking.toString(),
                        null,
                        "partial");
            }
            send(run, "error", Map.of("message", describe(e), "retryable", false));
        } finally {
            run.finish();
            runs.remove(run.conversationId, run);
        }
    }

    private static List<ChatMessage> toLangChain4j(
            List<io.github.beforeg.a1ex.core.chat.ChatMessage> history) {
        List<ChatMessage> messages = new ArrayList<>();
        for (var message : history) {
            switch (message.role()) {
                case USER -> messages.add(UserMessage.from(message.content()));
                case SYSTEM -> messages.add(SystemMessage.from(message.content()));
                case ASSISTANT ->
                        messages.add(
                                AiMessage.builder()
                                        .text(message.content())
                                        .thinking(
                                                message.thinking() == null
                                                        ? ""
                                                        : message.thinking())
                                        .build());
                case TOOL -> {
                    // 工具结果在 M3 接入，这里先当普通文本带回去
                    messages.add(UserMessage.from("[工具结果] " + message.content()));
                }
            }
        }
        return messages;
    }

    private static boolean isRetryable(Throwable error) {
        // LangChain4j 把常见 HTTP 错误映射成专门的异常（429 → RateLimitException，5xx →
        // InternalServerException），
        // 这些异常的消息里只有响应体、没有状态码，所以按类型判断
        if (error instanceof dev.langchain4j.exception.RateLimitException
                || error instanceof dev.langchain4j.exception.InternalServerException) {
            return true;
        }
        if (error instanceof dev.langchain4j.exception.HttpException httpException) {
            int status = httpException.statusCode();
            return status == 429
                    || status == 500
                    || status == 502
                    || status == 503
                    || status == 504;
        }
        String message = error.getMessage() == null ? "" : error.getMessage();
        return message.contains("429")
                || message.contains("500")
                || message.contains("502")
                || message.contains("503")
                || message.contains("504");
    }

    private static String describe(Throwable error) {
        String message =
                error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        return message.length() <= 300 ? message : message.substring(0, 300) + "…";
    }

    private static void send(ChatRun run, String event, Map<String, Object> data) {
        try {
            run.emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // 前端断连：停止生成并让部分内容落库
            run.cancel();
        }
    }

    /** 一次正在进行的回答。 */
    private static final class ChatRun {
        private final String conversationId;
        private final SseEmitter emitter;
        private final AtomicBoolean cancelled = new AtomicBoolean(false);

        private ChatRun(String conversationId, SseEmitter emitter) {
            this.conversationId = conversationId;
            this.emitter = emitter;
        }

        boolean cancelled() {
            return cancelled.get();
        }

        void cancel() {
            cancelled.set(true);
        }

        void finish() {
            try {
                emitter.complete();
            } catch (RuntimeException ignored) {
                // 已经完成或断连
            }
        }
    }
}
