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

/** Agent 循环：模型要工具 → 执行 → 再问一轮。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("Agent 循环")
class AgentLoopTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();
    private static final AtomicInteger CALLS = new AtomicInteger();
    private static final AtomicInteger MODE = new AtomicInteger(0);
    private static final HttpServer MODEL_SERVER = startModelServer();

    @Value("${local.server.port}")
    private int port;

    @Autowired private LocalAccessGuard guard;
    @Autowired private ConversationService conversations;
    @Autowired private MessageRepository messages;
    @Autowired private SettingsRepository settings;
    @Autowired private MemorySettings memorySettings;
    @Autowired private ApiKeyStore apiKeyStore;

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-agent-test-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 模式 0：第一次返回工具调用，之后返回正文；模式 1：永远返回工具调用（测步数上限）。 */
    private static HttpServer startModelServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/chat/completions", AgentLoopTest::handle);
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void handle(HttpExchange exchange) throws IOException {
        exchange.getRequestBody().readAllBytes();
        int call = CALLS.incrementAndGet();
        boolean toolCallTurn = MODE.get() == 1 || call == 1;
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
        try (var out = exchange.getResponseBody()) {
            if (toolCallTurn) {
                String chunk =
                        """
                        data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"call-%d",\
                        "type":"function","function":{"name":"current_time","arguments":"{}"}}]}}]}

                        data: {"choices":[{"index":0,"delta":{},"finish_reason":"tool_calls"}]}

                        data: [DONE]

                        """
                                .formatted(call);
                out.write(chunk.getBytes(StandardCharsets.UTF_8));
            } else {
                out.write(
                        ("data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"现在是 \"}}]}\n\n"
                                        + "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"工具给的 时间\"}}]}\n\n"
                                        + "data: [DONE]\n\n")
                                .getBytes(StandardCharsets.UTF_8));
            }
            out.flush();
        }
    }

    @DynamicPropertySource
    static void configDir(DynamicPropertyRegistry registry) {
        registry.add("a1ex.config-dir", () -> CONFIG_ROOT.resolve(".a1ex").toString());
    }

    @BeforeEach
    void prepare() {
        memorySettings.setEnabled(false);
        CALLS.set(0);
        MODE.set(0);
        settings.put(
                SettingsKeys.MODEL_BASE_URL,
                "http://127.0.0.1:" + MODEL_SERVER.getAddress().getPort());
        settings.put(SettingsKeys.MODEL_NAME, "deepseek-flash");
        apiKeyStore.write("sk-test-key");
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

    private List<SseEvent> stream(String conversationId, String content, String cookie)
            throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://127.0.0.1:"
                                                + port
                                                + "/api/conversations/"
                                                + conversationId
                                                + "/chat"))
                        .timeout(Duration.ofSeconds(60))
                        .header("Cookie", cookie)
                        .header("Content-Type", "application/json")
                        .header("Accept", "text/event-stream")
                        .POST(
                                HttpRequest.BodyPublishers.ofString(
                                        "{\"content\":\"" + content + "\"}"))
                        .build();
        HttpResponse<InputStream> response =
                client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        List<SseEvent> events = new ArrayList<>();
        try (var reader =
                new java.io.BufferedReader(
                        new java.io.InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            String event = null;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("event:")) {
                    event = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    events.add(new SseEvent(event, line.substring(5).trim()));
                }
            }
        }
        return events;
    }

    @Test
    @DisplayName("模型要工具 → 执行 → 再问一轮，最终回答落库")
    void runsToolAndContinues() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("工具测试");

        List<SseEvent> events = stream(conversation.id(), "现在几点", cookie);

        assertThat(events)
                .extracting(SseEvent::name)
                .contains("tool_request", "tool_result", "done");
        assertThat(
                        events.stream()
                                .filter(e -> e.name().equals("tool_request"))
                                .findFirst()
                                .orElseThrow()
                                .data())
                .contains("current_time");
        assertThat(
                        events.stream()
                                .filter(e -> e.name().equals("done"))
                                .findFirst()
                                .orElseThrow()
                                .data())
                .contains("\"status\":\"complete\"");

        var saved = messages.listByConversation(conversation.id());
        assertThat(saved).hasSize(2);
        assertThat(saved.get(1).content()).contains("工具给的");
        assertThat(CALLS.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("模型一直要工具时在步数上限处停止并说明原因")
    void stopsAtStepLimit() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("步数上限");
        MODE.set(1);

        List<SseEvent> events = stream(conversation.id(), "一直调用工具", cookie);

        assertThat(events.stream().anyMatch(e -> e.name().equals("error"))).isTrue();
        assertThat(
                        events.stream()
                                .filter(e -> e.name().equals("error"))
                                .findFirst()
                                .orElseThrow()
                                .data())
                .contains("步数上限");
        assertThat(CALLS.get()).isEqualTo(ChatService.MAX_STEPS);
        var saved = messages.listByConversation(conversation.id());
        assertThat(saved.get(1).status()).isEqualTo("partial");
    }
}
