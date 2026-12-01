package io.github.beforeg.a1ex.infra.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import io.github.beforeg.a1ex.core.model.ModelSettings;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DeepSeek 适配器")
class DeepSeekModelProviderTest {

    private HttpServer server;
    private final AtomicReference<String> lastRequestBody = new AtomicReference<>();

    private String startServer(String responseBody, boolean streaming) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/chat/completions",
                exchange -> {
                    lastRequestBody.set(
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8));
                    byte[] payload = responseBody.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders()
                            .add(
                                    "Content-Type",
                                    streaming ? "text/event-stream" : "application/json");
                    exchange.sendResponseHeaders(200, payload.length);
                    exchange.getResponseBody().write(payload);
                    exchange.close();
                });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static ModelSettings settings(String baseUrl) {
        return new ModelSettings(baseUrl, "sk-test-key", "deepseek-flash");
    }

    @Test
    @DisplayName("能力标记：工具、图片、思考都支持")
    void capabilities() {
        var capabilities =
                new DeepSeekModelProvider().capabilities(settings("https://api.deepseek.com"));

        assertThat(capabilities.tools()).isTrue();
        assertThat(capabilities.images()).isTrue();
        assertThat(capabilities.thinking()).isTrue();
        assertThat(capabilities.contextWindowTokens()).isGreaterThan(64_000);
    }

    @Test
    @DisplayName("流式：分别收到思考增量与正文增量，请求带 stream 与模型名")
    void streamsThinkingAndContent() throws Exception {
        String sse =
                """
                data: {"id":"1","object":"chat.completion.chunk","created":1,"model":"deepseek-flash",\
                "choices":[{"index":0,"delta":{"reasoning_content":"先想"},"finish_reason":null}]}

                data: {"id":"1","object":"chat.completion.chunk","created":1,"model":"deepseek-flash",\
                "choices":[{"index":0,"delta":{"content":"你好"},"finish_reason":null}]}

                data: {"id":"1","object":"chat.completion.chunk","created":1,"model":"deepseek-flash",\
                "choices":[{"index":0,"delta":{"content":"！"},"finish_reason":"stop"}]}

                data: [DONE]

                """;
        String baseUrl = startServer(sse, true);

        StringBuilder thinking = new StringBuilder();
        StringBuilder content = new StringBuilder();
        CompletableFuture<Void> finished = new CompletableFuture<>();

        new DeepSeekModelProvider()
                .streamingChatModel(settings(baseUrl))
                .chat(
                        ChatRequest.builder().messages(UserMessage.from("你好")).build(),
                        new StreamingChatResponseHandler() {
                            @Override
                            public void onPartialThinking(
                                    dev.langchain4j.model.chat.response.PartialThinking
                                            partialThinking) {
                                thinking.append(partialThinking.text());
                            }

                            @Override
                            public void onPartialResponse(String partialResponse) {
                                content.append(partialResponse);
                            }

                            @Override
                            public void onCompleteResponse(ChatResponse completeResponse) {
                                finished.complete(null);
                            }

                            @Override
                            public void onError(Throwable error) {
                                finished.completeExceptionally(error);
                            }
                        });

        finished.get(10, TimeUnit.SECONDS);

        assertThat(thinking.toString()).isEqualTo("先想");
        assertThat(content.toString()).isEqualTo("你好！");
        assertThat(lastRequestBody.get())
                .contains("\"stream\"")
                .contains("deepseek-flash")
                .contains("true");
    }

    @Test
    @DisplayName("非流式：拿到正文")
    void chatReturnsContent() throws IOException {
        String body =
                """
                {"id":"1","object":"chat.completion","created":1,"model":"deepseek-flash",
                 "choices":[{"index":0,"message":{"role":"assistant","content":"你好"},"finish_reason":"stop"}],
                 "usage":{"prompt_tokens":5,"completion_tokens":2,"total_tokens":7}}
                """;
        String baseUrl = startServer(body, false);

        String content =
                new DeepSeekModelProvider()
                        .chatModel(settings(baseUrl))
                        .chat(ChatRequest.builder().messages(UserMessage.from("你好")).build())
                        .aiMessage()
                        .text();

        assertThat(content).isEqualTo("你好");
    }

    @Test
    @DisplayName("没有 Key 时给出可读错误，不发请求")
    void requiresApiKey() {
        assertThatThrownBy(() ->
                        new DeepSeekModelProvider()
                                .chatModel(
                                        new ModelSettings("https://api.deepseek.com", "  ", "m")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("API Key");
    }

    @Test
    @DisplayName("地址结尾的斜杠会被规范化掉")
    void normalizesBaseUrl() {
        ModelSettings normalized =
                new ModelSettings("https://api.deepseek.com///", "sk-x", "m").normalized();

        assertThat(normalized.baseUrl()).isEqualTo("https://api.deepseek.com");
    }
}
