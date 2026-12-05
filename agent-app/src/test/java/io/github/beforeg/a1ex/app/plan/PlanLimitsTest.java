package io.github.beforeg.a1ex.app.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.app.security.LocalAccessGuard;
import io.github.beforeg.a1ex.infra.plan.PlanRepository;
import io.github.beforeg.a1ex.infra.plan.PlanStatus;
import io.github.beforeg.a1ex.infra.plan.StoredPlan;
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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 计划模式的 token 上限：超过估算上限立即停止、把原因告诉用户，并留下进度事件。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("计划上限")
class PlanLimitsTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();
    private static final HttpServer MODEL_SERVER = startModelServer();
    private static final String PLAN_JSON =
            "{\"goal\":\"写八步\",\"steps\":[\"步骤一\",\"步骤二\",\"步骤三\",\"步骤四\",\"步骤五\",\"步骤六\",\"步骤七\",\"步骤八\"]}";

    /** 每步输出约 15000 token（按字符数/2 估算）。 */
    private static final String HUGE_CONTENT = "长".repeat(30_000);

    @Value("${local.server.port}")
    private int port;

    @Autowired private LocalAccessGuard guard;
    @Autowired private ConversationService conversations;
    @Autowired private SettingsRepository settings;
    @Autowired private ApiKeyStore apiKeyStore;
    @Autowired private MemorySettings memorySettings;
    @Autowired private PlanRepository plans;

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-plan-limits-test-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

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
                        if (body.contains("任务规划器")) {
                            respondJson(exchange, PLAN_JSON);
                            return;
                        }
                        if (body.contains("记忆提取器")) {
                            respondJson(exchange, "[]");
                            return;
                        }
                        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                        exchange.sendResponseHeaders(200, 0);
                        try (var out = exchange.getResponseBody()) {
                            String payload =
                                    "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\""
                                            + HUGE_CONTENT
                                            + "\"}}]}\n\n";
                            out.write(payload.getBytes(StandardCharsets.UTF_8));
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
                        + "\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\""
                        + content.replace("\"", "\\\"")
                        + "\"},\"finish_reason\":\"stop\"}],"
                        + "\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":1,\"total_tokens\":2}}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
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
    @DisplayName("估算 token 超过上限时停止，报原因，计划记为失败，并保留进度事件")
    void stopsWhenTokenBudgetExceeded() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("计划上限");

        List<Event> events = streamAndApprove(conversation.id(), "写个八步计划", cookie);

        Event error =
                events.stream()
                        .filter(event -> "error".equals(event.name()))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("没有收到 error 事件：" + events));
        assertThat(error.data()).contains("上限").contains("已停止");

        List<Event> progress =
                events.stream().filter(event -> "plan_progress".equals(event.name())).toList();
        assertThat(progress).isNotEmpty();
        assertThat(progress.get(0).data()).contains("\"total\":8");

        StoredPlan plan = plans.listByConversation(conversation.id()).get(0);
        assertThat(plan.status()).isEqualTo(PlanStatus.FAILED);
        long done =
                plan.steps().stream()
                        .filter(step ->
                                step.status() == io.github.beforeg.a1ex.infra.plan.StepStatus.DONE)
                        .count();
        assertThat(done).isLessThan(8).isPositive();
    }

    private record Event(String name, String data) {}

    private List<Event> streamAndApprove(String conversationId, String content, String cookie)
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
                                        "{\"content\":\"" + content + "\",\"plan\":true}"))
                        .build();
        HttpResponse<InputStream> response =
                client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        List<Event> events = new ArrayList<>();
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
                    events.add(new Event(currentEvent, data));
                    if ("plan_required".equals(currentEvent)) {
                        approve(cookie, field(data, "requestId"));
                    }
                }
            }
        }
        return events;
    }

    private static String field(String json, String name) {
        String marker = "\"" + name + "\":\"";
        int start = json.indexOf(marker) + marker.length();
        return json.substring(start, json.indexOf('"', start));
    }

    private void approve(String cookie, String requestId) throws Exception {
        client.send(
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://127.0.0.1:"
                                                + port
                                                + "/api/plan-approvals/"
                                                + requestId))
                        .header("Cookie", cookie)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"approved\":true}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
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
