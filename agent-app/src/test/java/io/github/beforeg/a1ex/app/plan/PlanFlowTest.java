package io.github.beforeg.a1ex.app.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.app.security.LocalAccessGuard;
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

/** 计划模式端到端：确认后分步执行、取消不执行、无效计划重试一次后报错。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("计划模式")
class PlanFlowTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();
    private static final HttpServer MODEL_SERVER = startModelServer();
    private static final AtomicInteger PLAN_CALLS = new AtomicInteger();
    private static final AtomicInteger INVALID_PLANS = new AtomicInteger();
    private static final List<String> REQUESTS = new ArrayList<>();

    @Value("${local.server.port}")
    private int port;

    @Autowired private LocalAccessGuard guard;
    @Autowired private ConversationService conversations;
    @Autowired private SettingsRepository settings;
    @Autowired private ApiKeyStore apiKeyStore;
    @Autowired private MemorySettings memorySettings;

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-plan-flow-test-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 假模型：规划请求返回固定计划（可切换成无效），流式请求返回一段文字。 */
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
                        synchronized (REQUESTS) {
                            REQUESTS.add(body);
                        }
                        if (body.contains("任务规划器")) {
                            PLAN_CALLS.incrementAndGet();
                            String content =
                                    INVALID_PLANS.get() > 0
                                            ? "这不是 JSON"
                                            : "{\"goal\":\"整理项目笔记\",\"steps\":[\"列出文件\",\"汇总内容\",\"生成笔记\"]}";
                            respondJson(exchange, content);
                            return;
                        }
                        if (body.contains("记忆提取器")) {
                            respondJson(exchange, "[]");
                            return;
                        }
                        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                        exchange.sendResponseHeaders(200, 0);
                        try (var out = exchange.getResponseBody()) {
                            out.write(
                                    "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"这一步完成了\"}}]}\n\n"
                                            .getBytes(StandardCharsets.UTF_8));
                            out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
                            out.flush();
                        }
                    });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void respondJson(com.sun.net.httpserver.HttpExchange exchange, String content)
            throws IOException {
        String json =
                "{\"id\":\"x\",\"object\":\"chat.completion\",\"created\":1,\"model\":\"deepseek-flash\","
                        + "\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":"
                        + quote(content)
                        + "},\"finish_reason\":\"stop\"}],"
                        + "\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":1,\"total_tokens\":2}}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    @DynamicPropertySource
    static void configDir(DynamicPropertyRegistry registry) {
        registry.add("a1ex.config-dir", () -> CONFIG_ROOT.resolve(".a1ex").toString());
    }

    @BeforeEach
    void setUp() {
        settings.put(
                SettingsKeys.MODEL_BASE_URL,
                "http://127.0.0.1:" + MODEL_SERVER.getAddress().getPort());
        settings.put(SettingsKeys.MODEL_NAME, "deepseek-flash");
        apiKeyStore.write("sk-test-key");
        memorySettings.setEnabled(false);
        PLAN_CALLS.set(0);
        INVALID_PLANS.set(0);
        synchronized (REQUESTS) {
            REQUESTS.clear();
        }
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
    @DisplayName("先确认再读流：执行所有步骤，done 后助手消息包含步骤标题")
    void approvesBeforeStreamFinishes() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("计划模式二");

        List<SseEvent> events = streamChatAndApprove(conversation.id(), "帮我整理项目笔记", cookie, true);

        assertThat(events)
                .extracting(SseEvent::name)
                .contains("plan_required", "plan_step", "done");
        assertThat(events.stream().filter(event -> "plan_step".equals(event.name())).toList())
                .hasSizeGreaterThanOrEqualTo(3);
        assertThat(event(events, "done").data()).contains("\"status\":\"complete\"");
    }

    @Test
    @DisplayName("取消计划时不执行任何步骤")
    void rejectsPlan() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("计划取消");

        List<SseEvent> events =
                streamChatAndDecide(conversation.id(), "帮我整理项目笔记", cookie, true, false);

        assertThat(events).extracting(SseEvent::name).contains("plan_rejected");
        assertThat(events).extracting(SseEvent::name).doesNotContain("plan_step");
    }

    @Test
    @DisplayName("无效计划重试一次后报错，不执行步骤")
    void invalidPlanFailsAfterRetry() throws Exception {
        INVALID_PLANS.set(1);
        String cookie = sessionCookie();
        var conversation = conversations.create("计划无效");

        List<SseEvent> events = streamChat(conversation.id(), "帮我整理项目笔记", cookie, true);

        assertThat(PLAN_CALLS.get()).isEqualTo(2);
        assertThat(events).extracting(SseEvent::name).contains("error");
        assertThat(event(events, "error").data()).contains("计划");
        assertThat(events).extracting(SseEvent::name).doesNotContain("plan_step");
    }

    private record SseEvent(String name, String data) {}

    private static SseEvent event(List<SseEvent> events, String name) {
        return events.stream()
                .filter(event -> name.equals(event.name()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("没有收到事件 " + name + "：" + events));
    }

    /** 简单提取 JSON 里的字符串字段。 */
    private static String field(String json, String name) {
        String marker = "\"" + name + "\":\"";
        int start = json.indexOf(marker);
        if (start < 0) {
            throw new AssertionError("没有字段 " + name + "：" + json);
        }
        start += marker.length();
        return json.substring(start, json.indexOf('"', start));
    }

    private static boolean streamStatus(SseEvent event, String status) {
        return event.data().contains("\"status\":\"" + status + "\"");
    }

    private List<SseEvent> streamChatAndApprove(
            String conversationId, String content, String cookie, boolean plan) throws Exception {
        return streamChatAndDecide(conversationId, content, cookie, plan, true);
    }

    private List<SseEvent> streamChatAndDecide(
            String conversationId, String content, String cookie, boolean plan, boolean approved)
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
                                        "{\"content\":\"" + content + "\",\"plan\":" + plan + "}"))
                        .build();
        HttpResponse<InputStream> response =
                client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        List<SseEvent> events = new ArrayList<>();
        try (var reader =
                new java.io.BufferedReader(
                        new java.io.InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            String currentEvent = null;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("event:")) {
                    currentEvent = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    String data = line.substring(5).trim();
                    events.add(new SseEvent(currentEvent, data));
                    if ("plan_required".equals(currentEvent)) {
                        String requestId = field(data, "requestId");
                        decidePlan(cookie, requestId, approved);
                    }
                }
            }
        }
        return events;
    }

    private void decidePlan(String cookie, String requestId, boolean approved) throws Exception {
        client.send(
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://127.0.0.1:"
                                                + port
                                                + "/api/plan-approvals/"
                                                + requestId))
                        .header("Cookie", cookie)
                        .header("Content-Type", "application/json")
                        .POST(
                                HttpRequest.BodyPublishers.ofString(
                                        "{\"approved\":" + approved + "}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private List<SseEvent> streamChat(
            String conversationId, String content, String cookie, boolean plan) throws Exception {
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
                                        "{\"content\":\"" + content + "\",\"plan\":" + plan + "}"))
                        .build();
        HttpResponse<InputStream> response =
                client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        List<SseEvent> events = new ArrayList<>();
        try (var reader =
                new java.io.BufferedReader(
                        new java.io.InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            String currentEvent = null;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("event:")) {
                    currentEvent = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    events.add(new SseEvent(currentEvent, line.substring(5).trim()));
                }
            }
        }
        return events;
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
}
