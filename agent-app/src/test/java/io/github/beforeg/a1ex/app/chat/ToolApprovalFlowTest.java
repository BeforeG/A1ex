package io.github.beforeg.a1ex.app.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.app.security.LocalAccessGuard;
import io.github.beforeg.a1ex.core.tool.A1exTool;
import io.github.beforeg.a1ex.core.tool.ToolRegistry;
import io.github.beforeg.a1ex.core.tool.ToolRisk;
import io.github.beforeg.a1ex.infra.security.ApiKeyStore;
import io.github.beforeg.a1ex.infra.settings.MemorySettings;
import io.github.beforeg.a1ex.infra.settings.SettingsKeys;
import io.github.beforeg.a1ex.infra.settings.SettingsRepository;
import io.github.beforeg.a1ex.infra.tool.ToolAuditRepository;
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
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 需要确认的工具：拒绝不执行、确认后才执行、重复确认不重复执行、审计留痕。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(ToolApprovalFlowTest.TestTools.class)
@DisplayName("工具确认流程")
class ToolApprovalFlowTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();
    private static final AtomicInteger MODEL_CALLS = new AtomicInteger();
    private static final HttpServer MODEL_SERVER = startModelServer();
    private static final AtomicInteger WRITE_INVOCATIONS = new AtomicInteger();

    @Value("${local.server.port}")
    private int port;

    @Autowired private LocalAccessGuard guard;
    @Autowired private ConversationService conversations;
    @Autowired private SettingsRepository settings;
    @Autowired private MemorySettings memorySettings;
    @Autowired private ApiKeyStore apiKeyStore;
    @Autowired private ToolAuditRepository audit;

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    /** 测试用写工具：记录被真正执行的次数。 */
    static final class RecordingWriteTool implements A1exTool {
        @Override
        public String name() {
            return "recording_write";
        }

        @Override
        public String description() {
            return "测试用的写工具";
        }

        @Override
        public ToolRisk risk() {
            return ToolRisk.WRITE;
        }

        @Override
        public ToolSpecification specification() {
            return ToolSpecification.builder()
                    .name(name())
                    .description(description())
                    .parameters(
                            JsonObjectSchema.builder()
                                    .addStringProperty("path")
                                    .required("path")
                                    .build())
                    .build();
        }

        @Override
        public String execute(Map<String, Object> arguments) {
            WRITE_INVOCATIONS.incrementAndGet();
            return "写入成功：" + arguments.get("path");
        }

        @Override
        public java.util.Optional<io.github.beforeg.a1ex.core.tool.ToolPreview> preview(
                Map<String, Object> arguments) {
            return java.util.Optional.of(
                    new io.github.beforeg.a1ex.core.tool.ToolPreview(
                            "要写入文件 " + arguments.get("path"), "C:\\测试\\a.txt", "+新的一行"));
        }
    }

    /** 用测试工具覆盖注册表。 */
    @TestConfiguration
    static class TestTools {
        @Bean
        @Primary
        ToolRegistry testToolRegistry() {
            return new ToolRegistry(List.of(new RecordingWriteTool()));
        }
    }

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-approval-test-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 模型总是先要求写文件，再给最终回答。 */
    private static HttpServer startModelServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext(
                    "/chat/completions",
                    exchange -> {
                        exchange.getRequestBody().readAllBytes();
                        int call = MODEL_CALLS.incrementAndGet();
                        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                        exchange.sendResponseHeaders(200, 0);
                        try (var out = exchange.getResponseBody()) {
                            if (call == 1) {
                                out.write(
                                        ("data: {\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,"
                                                        + "\"id\":\"call-w1\",\"type\":\"function\",\"function\":"
                                                        + "{\"name\":\"recording_write\",\"arguments\":\"{\\\"path\\\":\\\"a.txt\\\"}\"}}]}}]}\n\n"
                                                        + "data: {\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"tool_calls\"}]}\n\n"
                                                        + "data: [DONE]\n\n")
                                                .getBytes(StandardCharsets.UTF_8));
                            } else {
                                out.write(
                                        "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"写完了\"}}]}\n\ndata: [DONE]\n\n"
                                                .getBytes(StandardCharsets.UTF_8));
                            }
                        }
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
    void prepare() {
        memorySettings.setEnabled(false);
        MODEL_CALLS.set(0);
        WRITE_INVOCATIONS.set(0);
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

    private String startStream(String conversationId, String cookie, List<SseEvent> sink)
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
                        .POST(HttpRequest.BodyPublishers.ofString("{\"content\":\"帮我写文件\"}"))
                        .build();
        HttpResponse<InputStream> response =
                client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (var reader =
                new java.io.BufferedReader(
                        new java.io.InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            String event = null;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("event:")) {
                    event = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    synchronized (sink) {
                        sink.add(new SseEvent(event, line.substring(5).trim()));
                    }
                }
            }
        }
        return "";
    }

    private boolean approve(String requestId, boolean approved, String cookie) throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(
                                        URI.create(
                                                "http://127.0.0.1:"
                                                        + port
                                                        + "/api/tool-approvals/"
                                                        + requestId))
                                .timeout(Duration.ofSeconds(10))
                                .header("Cookie", cookie)
                                .header("Content-Type", "application/json")
                                .POST(
                                        HttpRequest.BodyPublishers.ofString(
                                                "{\"approved\":" + approved + "}"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        return response.body().contains("\"applied\":true");
    }

    private static String requestIdOf(SseEvent event) {
        String data = event.data();
        int start = data.indexOf("\"requestId\":\"") + 13;
        int end = data.indexOf('"', start);
        return data.substring(start, end);
    }

    @Test
    @DisplayName("确认后执行一次，重复确认不再执行，审计里有 pending 与 allowed")
    void approvesOnceThenExecutes() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("确认测试");
        List<SseEvent> events = new ArrayList<>();
        Thread reader =
                Thread.ofVirtual()
                        .start(() -> {
                            try {
                                startStream(conversation.id(), cookie, events);
                            } catch (Exception ignored) {
                                // 流结束
                            }
                        });

        SseEvent approval = waitFor(events, "approval_required");
        String requestId = requestIdOf(approval);
        assertThat(approval.data()).contains("preview").contains("要写入文件");

        assertThat(approve(requestId, true, cookie)).isTrue();
        // 重复确认：不生效，工具不会执行第二次
        assertThat(approve(requestId, true, cookie)).isFalse();

        reader.join(Duration.ofSeconds(30));

        assertThat(WRITE_INVOCATIONS.get()).isEqualTo(1);
        assertThat(events)
                .extracting(SseEvent::name)
                .contains("tool_request", "tool_result", "done");
        var decisions =
                audit.recent(10).stream()
                        .filter(entry -> entry.toolName().equals("recording_write"))
                        .map(ToolAuditRepository.ToolAuditEntry::decision)
                        .toList();
        assertThat(decisions).contains("pending", "allowed");
    }

    @Test
    @DisplayName("拒绝后不执行，工具结果告诉模型被拒绝")
    void rejectsWithoutExecuting() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("拒绝测试");
        List<SseEvent> events = new ArrayList<>();
        Thread reader =
                Thread.ofVirtual()
                        .start(() -> {
                            try {
                                startStream(conversation.id(), cookie, events);
                            } catch (Exception ignored) {
                                // 流结束
                            }
                        });

        SseEvent approval = waitFor(events, "approval_required");
        assertThat(approve(requestIdOf(approval), false, cookie)).isTrue();

        reader.join(Duration.ofSeconds(30));

        assertThat(WRITE_INVOCATIONS.get()).isZero();
        assertThat(
                        events.stream()
                                .filter(e -> e.name().equals("tool_result"))
                                .findFirst()
                                .orElseThrow()
                                .data())
                .contains("拒绝");
        var decisions =
                audit.recent(10).stream()
                        .filter(entry -> entry.toolName().equals("recording_write"))
                        .map(ToolAuditRepository.ToolAuditEntry::decision)
                        .toList();
        assertThat(decisions).contains("rejected");
    }

    private static SseEvent waitFor(List<SseEvent> events, String name)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            synchronized (events) {
                for (SseEvent event : events) {
                    if (name.equals(event.name())) {
                        return event;
                    }
                }
            }
            Thread.sleep(50);
        }
        throw new IllegalStateException("等不到事件：" + name);
    }
}
