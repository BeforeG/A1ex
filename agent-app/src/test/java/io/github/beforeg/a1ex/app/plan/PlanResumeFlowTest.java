package io.github.beforeg.a1ex.app.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.beforeg.a1ex.app.security.LocalAccessGuard;
import io.github.beforeg.a1ex.infra.plan.PlanRepository;
import io.github.beforeg.a1ex.infra.plan.StepStatus;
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

/** 计划续跑：只执行没完成的步骤，已完成的写操作不会被重跑。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("计划续跑")
class PlanResumeFlowTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();
    private static final HttpServer MODEL_SERVER = startModelServer();
    private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();

    @Value("${local.server.port}")
    private int port;

    @Autowired private LocalAccessGuard guard;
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
            return Files.createTempDirectory("a1ex-plan-resume-test-");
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
                        synchronized (REQUESTS) {
                            REQUESTS.add(body);
                        }
                        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                        exchange.sendResponseHeaders(200, 0);
                        try (var out = exchange.getResponseBody()) {
                            out.write(
                                    "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"完成\"}}]}\n\n"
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
    @DisplayName("续跑只执行 pending 步骤，已完成的步骤不会被再次执行")
    void resumesOnlyPendingSteps() throws Exception {
        String cookie = sessionCookie();
        String conversationId = createConversation(cookie, "续跑测试");
        String planId = plans.savePending(conversationId, "整理笔记", List.of("第一步写文件", "第二步汇总"));
        StoredPlan plan = plans.find(planId).orElseThrow();
        // 模拟重启前：第一步已完成（写操作已经做过），第二步还没执行
        plans.updateStatus(planId, io.github.beforeg.a1ex.infra.plan.PlanStatus.RUNNING);
        plans.startStep(plan.steps().get(0).id());
        plans.finishStep(plan.steps().get(0).id(), "已写入 a.txt");
        plans.updateStatus(planId, io.github.beforeg.a1ex.infra.plan.PlanStatus.SUSPENDED);

        List<String> events = resume(conversationId, planId, cookie);

        assertThat(events).contains("plan_step", "done");
        assertThat(REQUESTS).noneSatisfy(body -> assertThat(body).contains("现在执行第 1 步"));
        assertThat(REQUESTS).anySatisfy(body -> assertThat(body).contains("现在执行第 2 步"));

        StoredPlan updated = plans.find(planId).orElseThrow();
        assertThat(updated.status()).isEqualTo(io.github.beforeg.a1ex.infra.plan.PlanStatus.DONE);
        assertThat(updated.steps().get(0).status()).isEqualTo(StepStatus.DONE);
        assertThat(updated.steps().get(0).result()).isEqualTo("已写入 a.txt");
        assertThat(updated.steps().get(1).status()).isEqualTo(StepStatus.DONE);
    }

    @Test
    @DisplayName("查询计划列表能看到步骤状态")
    void listsPlans() throws Exception {
        String cookie = sessionCookie();
        String conversationId = createConversation(cookie, "列表测试");
        plans.savePending(conversationId, "目标", List.of("一", "二"));

        HttpResponse<String> response =
                get(cookie, "/api/conversations/" + conversationId + "/plans");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"goal\":\"目标\"").contains("\"pending\"");
    }

    private List<String> resume(String conversationId, String planId, String cookie)
            throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://127.0.0.1:"
                                                + port
                                                + "/api/conversations/"
                                                + conversationId
                                                + "/plans/"
                                                + planId
                                                + "/resume"))
                        .timeout(Duration.ofSeconds(30))
                        .header("Cookie", cookie)
                        .header("Accept", "text/event-stream")
                        .POST(HttpRequest.BodyPublishers.ofString("{}"))
                        .build();
        HttpResponse<InputStream> response =
                client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        List<String> events = new ArrayList<>();
        try (var reader =
                new java.io.BufferedReader(
                        new java.io.InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("event:")) {
                    events.add(line.substring(6).trim());
                }
            }
        }
        return events;
    }

    private String createConversation(String cookie, String title) throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(
                                        URI.create(
                                                "http://127.0.0.1:" + port + "/api/conversations"))
                                .header("Cookie", cookie)
                                .header("Content-Type", "application/json")
                                .POST(
                                        HttpRequest.BodyPublishers.ofString(
                                                "{\"title\":\"" + title + "\"}"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        String body = response.body();
        String marker = "\"id\":\"";
        int start = body.indexOf(marker);
        start += marker.length();
        return body.substring(start, body.indexOf('"', start));
    }

    private HttpResponse<String> get(String cookie, String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Cookie", cookie)
                        .GET()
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
