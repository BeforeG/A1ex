package io.github.beforeg.a1ex.app.image;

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
import java.util.Base64;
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

/** 图片输入：校验大小/张数、落库、历史接口、发给模型的是 data URL；不支持时入口禁用。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("图片输入")
class ImageChatTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();
    private static final HttpServer MODEL_SERVER = startModelServer();
    private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();
    private static final String PNG_BASE64 =
            Base64.getEncoder()
                    .encodeToString(
                            new byte[] {
                                (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4
                            });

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
            return Files.createTempDirectory("a1ex-image-chat-test-");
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
                        if (body.contains("记忆提取器")) {
                            respondJson(exchange, "[]");
                            return;
                        }
                        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                        exchange.sendResponseHeaders(200, 0);
                        try (var out = exchange.getResponseBody()) {
                            out.write(
                                    "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"我看到图片了\"}}]}\n\n"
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
                        + "\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\""
                        + content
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
    @DisplayName("带图片提问：模型收到 data URL，图片落库并能按 id 取回原图")
    void sendsImageToModelAndStoresIt() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("图片测试");
        assertThat(get(cookie, "/api/settings/capabilities").body()).contains("\"images\":true");

        HttpResponse<String> response =
                postChat(
                        conversation.id(),
                        cookie,
                        "{\"content\":\"这是什么\",\"images\":[{\"mimeType\":\"image/png\",\"data\":\""
                                + PNG_BASE64
                                + "\"}]}");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(REQUESTS).anySatisfy(body -> assertThat(body).contains("data:image/png;base64"));

        String images = get(cookie, "/api/conversations/" + conversation.id() + "/images").body();
        assertThat(images).contains("image/png").contains("\"ordinal\":1");
        String imageId = images.substring(images.indexOf("\"id\":\"") + 6);
        imageId = imageId.substring(0, imageId.indexOf('"'));
        HttpResponse<byte[]> bytes = getBytes(cookie, "/api/message-images/" + imageId);
        assertThat(bytes.statusCode()).isEqualTo(200);
        assertThat(bytes.headers().firstValue("content-type").orElse("")).contains("image/png");
        assertThat(bytes.body()).isNotEmpty();
    }

    @Test
    @DisplayName("超过 4 张或类型不支持时返回 400")
    void rejectsInvalidImages() throws Exception {
        String cookie = sessionCookie();
        var conversation = conversations.create("图片校验");
        StringBuilder many = new StringBuilder();
        for (int index = 0; index < 5; index++) {
            if (index > 0) {
                many.append(',');
            }
            many.append("{\"mimeType\":\"image/png\",\"data\":\"").append(PNG_BASE64).append("\"}");
        }

        assertThat(
                        postChat(
                                        conversation.id(),
                                        cookie,
                                        "{\"content\":\"五张图\",\"images\":[" + many + "]}")
                                .body())
                .contains("最多附 4 张图片");
        assertThat(
                        postChat(
                                        conversation.id(),
                                        cookie,
                                        "{\"content\":\"gif\",\"images\":[{\"mimeType\":\"image/gif\",\"data\":\""
                                                + PNG_BASE64
                                                + "\"}]}")
                                .body())
                .contains("不支持的图片类型");
    }

    private HttpResponse<String> postChat(String conversationId, String cookie, String body)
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
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
        HttpResponse<InputStream> response =
                client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        String responseBody;
        try (InputStream stream = response.body()) {
            responseBody = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        String finalBody = responseBody;
        int status = response.statusCode();
        return new HttpResponse<>() {
            @Override
            public int statusCode() {
                return status;
            }

            @Override
            public HttpRequest request() {
                return request;
            }

            @Override
            public java.util.Optional<HttpResponse<String>> previousResponse() {
                return java.util.Optional.empty();
            }

            @Override
            public java.net.http.HttpHeaders headers() {
                return response.headers();
            }

            @Override
            public String body() {
                return finalBody;
            }

            @Override
            public java.util.Optional<javax.net.ssl.SSLSession> sslSession() {
                return java.util.Optional.empty();
            }

            @Override
            public URI uri() {
                return request.uri();
            }

            @Override
            public HttpClient.Version version() {
                return HttpClient.Version.HTTP_1_1;
            }
        };
    }

    private HttpResponse<String> get(String cookie, String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Cookie", cookie)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<byte[]> getBytes(String cookie, String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Cookie", cookie)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray());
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
