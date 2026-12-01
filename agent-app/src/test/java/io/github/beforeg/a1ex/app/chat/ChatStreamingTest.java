package io.github.beforeg.a1ex.app.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.app.security.LocalAccessGuard;
import io.github.beforeg.a1ex.infra.conversation.MessageRepository;
import io.github.beforeg.a1ex.infra.security.ApiKeyStore;
import io.github.beforeg.a1ex.infra.settings.MemorySettings;
import io.github.beforeg.a1ex.infra.settings.SettingsKeys;
import io.github.beforeg.a1ex.infra.settings.SettingsRepository;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 流式对话的端到端测试：真实 SSE + 假的 OpenAI 兼容服务。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("流式对话")
class ChatStreamingTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();
    private static final HttpServer MODEL_SERVER = startModelServer();
    private static final AtomicInteger CALLS = new AtomicInteger();

    @Value("${local.server.port}")
    private int port;

    @Autowired private LocalAccessGuard guard;
    @Autowired private ConversationService conversations;
    @Autowired private MessageRepository messages;
    @Autowired private SettingsRepository settings;
    @Autowired private MemorySettings memorySettings;
    @Autowired private ApiKeyStore apiKeyStore;
    @Autowired private ChatService chatService;

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-chat-test-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 假模型服务：第一次调用返回 429，之后正常流式返回。 */
    private static HttpServer startModelServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/chat/completions", ChatStreamingTest::handleModelRequest);
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void handleModelRequest(HttpExchange exchange) throws IOException {
        // 读掉请求体，避免连接复用出问题
        exchange.getRequestBody().readAllBytes();
        int call = CALLS.incrementAndGet();
        if (call == 1) {
            byte[] body =
                    "{\"error\":{\"message\":\"rate limited\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(429, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
            return;
        }
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
        try (var out = exchange.getResponseBody()) {
            writeChunk(
                    out,
                    "{\"choices\":[{\"index\":0,\"delta\":{\"reasoning_content\":\"先想一想\"}}]}");
            sleep(150);
            writeChunk(out, "{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"你好\"}}]}");
            sleep(300);
            writeChunk(out, "{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"，我是 A1ex\"}}]}");
            out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    private static void writeChunk(java.io.OutputStream out, String json) throws IOException {
        out.write(("data: " + json + "\n\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @DynamicPropertySource
    static void configDir(DynamicPropertyRegistry registry) {
        registry.add("a1ex.config-dir", () -> CONFIG_ROOT.resolve(".a1ex").toString());
    }

    @BeforeEach
    void pointModelToFakeServer() {
        settings.put(
                SettingsKeys.MODEL_BASE_URL,
                "http://127.0.0.1:" + MODEL_SERVER.getAddress().getPort());
        settings.put(SettingsKeys.MODEL_NAME, "deepseek-flash");
        apiKeyStore.write("sk-test-key");
        memorySettings.setEnabled(false);
        CALLS.set(0);
    }

    @AfterAll
    static void cleanUp() {
        MODEL_SERVER.stop(0);
        try (var walk = Files.walk(CONFIG_ROOT)) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 交给临时目录清理
                }
            }
        } catch (IOException ignored) {
            // 忽略
        }
    }

    private String sessionCookie() throws Exception {
        HttpResponse<String> auth =
                client.send(
                        HttpRequest.newBuilder(
                                        URI.create(
                                                "http://127.0.0.1:"
                                                        + port
                                                        + "/auth?token="
                                                        + guard.launchToken()))
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        return auth.headers().allValues("set-cookie").stream()
                .filter(value -> value.startsWith("a1ex_session="))
                .findFirst()
                .orElseThrow()
                .split(";", 2)[0];
    }

    private record SseEvent(String name, String data) {}

    private List<SseEvent> streamChat(String conversationId, String content, String cookie)
            throws Exception {
        return streamChat(conversationId, content, cookie, new ArrayList<>());
    }

    private List<SseEvent> streamChat(
            String conversationId, String content, String cookie, List<SseEvent> sink)
            throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://127.0.0.1:"
                                                + port
                                                + "/api/conversations/"
                                                + conversationId
                                                + "/chat"))
                        .timeout(Duration.ofSeconds(30))
                        .header("Cookie", cookie)
                        .header("Content-Type", "application/json")
                        .header("Accept", "text/event-stream")
                        .POST(
                                HttpRequest.BodyPublishers.ofString(
                                        "{\"content\":\"" + content + "\"}"))
                        .build();
        HttpResponse<InputStream> response =
                client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        List<SseEvent> events = sink;
        try (var reader =
                new java.io.BufferedReader(
                        new java.io.InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            String currentEvent = null;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("event:")) {
                    currentEvent = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    synchronized (events) {
                        events.add(new SseEvent(currentEvent, line.substring(5).trim()));
                    }
                }
            }
        }
        return events;
    }

    @Test
    @DisplayName("限流后重试成功：收到思考、正文增量与 done，助手消息落库")
    void retriesOnRateLimitAndStreams() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("流式测试");

        List<SseEvent> events = streamChat(conversation.id(), "你好", cookie);

        assertThat(events).extracting(SseEvent::name).contains("thinking", "token", "done");
        assertThat(
                        events.stream()
                                .filter(e -> e.name().equals("token"))
                                .map(SseEvent::data)
                                .toList())
                .anyMatch(data -> data.contains("你好"));
        assertThat(events.getLast().name()).isEqualTo("done");

        var saved = messages.listByConversation(conversation.id());
        assertThat(saved).hasSize(2);
        assertThat(saved.get(1).content()).contains("我是 A1ex");
        assertThat(saved.get(1).thinking()).contains("先想一想");
        assertThat(saved.get(1).status()).isEqualTo("complete");
    }

    @Test
    @DisplayName("停止生成：部分内容落库并标记 partial")
    void stopMarksPartial() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("停止测试");
        List<SseEvent> events = java.util.Collections.synchronizedList(new ArrayList<>());
        Thread reader =
                Thread.ofVirtual()
                        .start(() -> {
                            try {
                                streamChat(conversation.id(), "写长一点", cookie, events);
                            } catch (Exception e) {
                                // 停止后连接关闭属正常
                            }
                        });

        // 等第一个 token 出来再停
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline
                && events.stream().noneMatch(e -> e.name().equals("token"))) {
            Thread.sleep(50);
        }
        boolean stopped = chatService.stop(conversation.id());
        reader.join(Duration.ofSeconds(20));

        assertThat(stopped).isTrue();
        var saved = messages.listByConversation(conversation.id());
        assertThat(saved).hasSize(2);
        assertThat(saved.get(1).status()).isEqualTo("partial");
        assertThat(saved.get(1).content()).isNotBlank();
    }

    @Test
    @DisplayName("没有配置 Key 时给出 error 事件，且不写入助手消息")
    void failsWithoutApiKey() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("缺 Key");
        apiKeyStore.clear();

        List<SseEvent> events = streamChat(conversation.id(), "你好", cookie);

        assertThat(events).extracting(SseEvent::name).contains("error");
        assertThat(events.stream().anyMatch(e -> e.data().contains("API Key"))).isTrue();
        assertThat(messages.listByConversation(conversation.id())).hasSize(1);
    }
}
