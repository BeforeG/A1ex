package io.github.beforeg.a1ex.app.memory;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.app.security.LocalAccessGuard;
import io.github.beforeg.a1ex.infra.memory.MemoryEntry;
import io.github.beforeg.a1ex.infra.memory.MemoryRepository;
import io.github.beforeg.a1ex.infra.memory.MemoryStatus;
import io.github.beforeg.a1ex.infra.security.ApiKeyStore;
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
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 端到端：聊天结束后异步提取记忆、存成待确认，且没有确认就不生效。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("记忆提取流程")
class MemoryExtractionFlowTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();
    private static final HttpServer MODEL_SERVER = startModelServer();
    private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();

    @Value("${local.server.port}")
    private int port;

    @Autowired private LocalAccessGuard guard;
    @Autowired private ConversationService conversations;
    @Autowired private SettingsRepository settings;
    @Autowired private ApiKeyStore apiKeyStore;
    @Autowired private MemoryRepository memories;

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-memory-flow-test-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 假模型：流式请求返回一句回答，非流式请求（记忆提取）返回固定 JSON。 */
    private static HttpServer startModelServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext(
                    "/chat/completions",
                    exchange -> {
                        String body =
                                new String(
                                        exchange.getRequestBody().readAllBytes(),
                                        StandardCharsets.UTF_8);
                        REQUESTS.add(body);
                        // 记忆提取走非流式接口，提示词里有「记忆提取器」；正常对话走流式接口
                        if (!body.contains("记忆提取器")) {
                            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                            exchange.sendResponseHeaders(200, 0);
                            try (var out = exchange.getResponseBody()) {
                                out.write(
                                        "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"好的，我会简洁一点\"}}]}\n\n"
                                                .getBytes(StandardCharsets.UTF_8));
                                out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
                                out.flush();
                            }
                            return;
                        }
                        String json =
                                """
                                {"id":"x","object":"chat.completion","created":1,"model":"deepseek-flash",\
                                "choices":[{"index":0,"message":{"role":"assistant","content":"[{\\"kind\\":\\"preference\\",\\"content\\":\\"用户喜欢简洁的回答\\"}]"},"finish_reason":"stop"}],\
                                "usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}
                                """;
                        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                        exchange.getResponseHeaders().add("Content-Type", "application/json");
                        exchange.sendResponseHeaders(200, bytes.length);
                        exchange.getResponseBody().write(bytes);
                        exchange.close();
                    });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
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
        REQUESTS.clear();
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

    @Test
    @DisplayName("回答结束后提取出一条待确认记忆，确认列表仍为空")
    void extractsPendingMemoryAfterChat() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("记忆提取");

        streamChat(conversation.id(), "以后回答简洁一点", cookie);

        List<MemoryEntry> pending = awaitPending(1);
        assertThat(pending).hasSize(1);
        assertThat(pending.get(0).content()).isEqualTo("用户喜欢简洁的回答");
        assertThat(pending.get(0).status()).isEqualTo(MemoryStatus.PENDING);
        assertThat(memories.listConfirmed()).isEmpty();
        assertThat(REQUESTS.stream().anyMatch(body -> !body.contains("\"stream\":true"))).isTrue();
    }

    private List<MemoryEntry> awaitPending(int expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        List<MemoryEntry> pending = List.of();
        while (System.currentTimeMillis() < deadline) {
            pending = memories.listByStatus(MemoryStatus.PENDING);
            if (pending.size() >= expected) {
                return pending;
            }
            Thread.sleep(100);
        }
        return pending;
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

    private void streamChat(String conversationId, String content, String cookie) throws Exception {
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
        try (var reader =
                new java.io.BufferedReader(
                        new java.io.InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            while (reader.readLine() != null) {
                // 读到流结束即可，事件内容不在这里断言
            }
        }
    }
}
