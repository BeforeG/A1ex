package io.github.beforeg.a1ex.app.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.app.security.LocalAccessGuard;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import io.github.beforeg.a1ex.infra.knowledge.DocumentFormat;
import io.github.beforeg.a1ex.infra.knowledge.DocumentRepository;
import io.github.beforeg.a1ex.infra.knowledge.EmbeddedChunk;
import io.github.beforeg.a1ex.infra.knowledge.KnowledgeIndex;
import io.github.beforeg.a1ex.infra.knowledge.TextEmbedder;
import io.github.beforeg.a1ex.infra.security.ApiKeyStore;
import io.github.beforeg.a1ex.infra.settings.KnowledgeSettings;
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
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 知识库注入的端到端测试：导入资料后提问，资料出现在给模型的系统提示里，并作为 sources 事件发给前端。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("知识库注入")
class KnowledgeInjectionTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();
    private static final HttpServer MODEL_SERVER = startModelServer();
    private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();

    @Value("${local.server.port}")
    private int port;

    @Autowired private LocalAccessGuard guard;
    @Autowired private ConversationService conversations;
    @Autowired private SettingsRepository settings;
    @Autowired private ApiKeyStore apiKeyStore;
    @Autowired private DocumentRepository documents;
    @Autowired private KnowledgeIndex knowledgeIndex;
    @Autowired private KnowledgeSettings knowledgeSettings;
    @Autowired private MemorySettings memorySettings;
    @Autowired private DataDirectory dataDirectory;

    /** 用假嵌入代替 ONNX 模型：所有文本都得到同一个向量，相似度恒为 1，方便断言注入内容。 */
    @TestConfiguration
    static class FakeEmbeddingConfiguration {
        @Bean
        @Primary
        TextEmbedder fakeTextEmbedder() {
            return new TextEmbedder() {
                @Override
                public float[] embed(String text) {
                    return new float[] {1f, 0f};
                }

                @Override
                public List<float[]> embedAll(List<String> texts) {
                    return texts.stream().map(text -> new float[] {1f, 0f}).toList();
                }
            };
        }
    }

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-knowledge-injection-test-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 假模型服务：记录请求体，按正常 SSE 返回一句回答。 */
    private static HttpServer startModelServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext(
                    "/chat/completions",
                    exchange -> {
                        REQUESTS.add(
                                new String(
                                        exchange.getRequestBody().readAllBytes(),
                                        StandardCharsets.UTF_8));
                        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                        exchange.sendResponseHeaders(200, 0);
                        try (var out = exchange.getResponseBody()) {
                            out.write(
                                    "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"根据资料，A1ex 支持私有知识库\"}}]}\n\n"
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
    void pointModelToFakeServer() {
        settings.put(
                SettingsKeys.MODEL_BASE_URL,
                "http://127.0.0.1:" + MODEL_SERVER.getAddress().getPort());
        settings.put(SettingsKeys.MODEL_NAME, "deepseek-flash");
        apiKeyStore.write("sk-test-key");
        knowledgeSettings.setEnabled(true);
        memorySettings.setEnabled(false);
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
    @Order(1)
    @DisplayName("导入的资料被检索到：模型上下文里有资料，前端收到 sources 事件")
    void injectsKnowledgeAndSendsSources() throws Exception {
        String file = dataDirectory.filesDir().resolve("产品说明.md").toString();
        Files.createDirectories(Path.of(file).getParent());
        Files.writeString(Path.of(file), "A1ex 支持私有知识库", StandardCharsets.UTF_8);
        var document =
                documents.save(
                        "产品说明",
                        file,
                        DocumentFormat.MARKDOWN,
                        20,
                        "sha-injection-test",
                        List.of(new EmbeddedChunk("A1ex 支持私有知识库", new float[] {1f, 0f})));
        try {
            knowledgeIndex.documentImported(
                    document.id(),
                    document.title(),
                    List.of(new EmbeddedChunk("A1ex 支持私有知识库", new float[] {1f, 0f})));

            String cookie = sessionCookie();
            var conversation = conversations.create("知识库注入测试");
            List<SseEvent> events = streamChat(conversation.id(), "A1ex 的知识库怎么用？", cookie);

            SseEvent sources =
                    events.stream()
                            .filter(event -> "sources".equals(event.name()))
                            .findFirst()
                            .orElseThrow(() -> new AssertionError("没有收到 sources 事件：" + events));
            assertThat(sources.data())
                    .contains("\"title\":\"产品说明\"")
                    .contains("\"index\":1")
                    .contains("A1ex 支持私有知识库");

            assertThat(REQUESTS).hasSize(1);
            String modelRequest = REQUESTS.get(0);
            assertThat(modelRequest)
                    .contains("以下是用户知识库中检索到的资料")
                    .contains("[1] 标题：产品说明")
                    .contains("A1ex 支持私有知识库")
                    .contains("不要编造");
        } finally {
            documents.delete(document.id());
            knowledgeIndex.documentDeleted(document.id());
        }
    }

    @Test
    @Order(2)
    @DisplayName("总开关关掉后不检索：没有 sources 事件，提示里也没有资料")
    void disabledSwitchSkipsRetrieval() throws Exception {
        knowledgeSettings.setEnabled(false);

        String cookie = sessionCookie();
        var conversation = conversations.create("关闭知识库");
        List<SseEvent> events = streamChat(conversation.id(), "A1ex 的知识库怎么用？", cookie);

        assertThat(events).extracting(SseEvent::name).doesNotContain("sources");
        assertThat(REQUESTS).hasSize(1);
        assertThat(REQUESTS.get(0)).doesNotContain("以下是用户知识库中检索到的资料");
    }

    @Test
    @Order(3)
    @DisplayName("开着但知识库为空时发空的 sources 事件，让界面如实说明")
    void emptyKnowledgeSendsEmptySources() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("空知识库");
        List<SseEvent> events = streamChat(conversation.id(), "A1ex 的知识库怎么用？", cookie);

        SseEvent sources =
                events.stream()
                        .filter(event -> "sources".equals(event.name()))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("没有收到 sources 事件：" + events));
        assertThat(sources.data()).contains("\"snippets\":[]");
        assertThat(REQUESTS.get(0)).doesNotContain("以下是用户知识库中检索到的资料");
    }

    private record SseEvent(String name, String data) {}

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

    private List<SseEvent> streamChat(String conversationId, String content, String cookie)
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
}
