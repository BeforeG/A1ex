package io.github.beforeg.a1ex.app.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.app.security.LocalAccessGuard;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 会话接口的集成测试：真实 HTTP + 会话 Cookie。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("会话接口")
class ConversationApiTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();

    @Value("${local.server.port}")
    private int port;

    @Autowired private LocalAccessGuard guard;

    @Autowired
    private io.github.beforeg.a1ex.app.conversation.ConversationService conversationService;

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-conversation-test-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void configDir(DynamicPropertyRegistry registry) {
        registry.add("a1ex.config-dir", () -> CONFIG_ROOT.resolve(".a1ex").toString());
    }

    @AfterAll
    static void cleanUp() {
        try (var walk = Files.walk(CONFIG_ROOT)) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 可能被占用，交给临时目录清理
                }
            }
        } catch (IOException ignored) {
            // 忽略
        }
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private String sessionCookie() throws Exception {
        HttpResponse<String> auth =
                client.send(
                        HttpRequest.newBuilder(uri("/auth?token=" + guard.launchToken()))
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        return auth.headers().allValues("set-cookie").stream()
                .filter(value -> value.startsWith("a1ex_session="))
                .findFirst()
                .orElseThrow()
                .split(";", 2)[0];
    }

    private HttpResponse<String> send(String method, String path, String cookie, String body)
            throws Exception {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(uri(path))
                        .timeout(Duration.ofSeconds(10))
                        .header("Cookie", cookie);
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json")
                    .method(
                            method,
                            HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("新建、列出、改名、删除会话")
    void managesConversations() throws Exception {
        String cookie = sessionCookie();

        HttpResponse<String> created =
                send("POST", "/api/conversations", cookie, "{\"title\":\"第一个会话\"}");
        assertThat(created.statusCode()).isEqualTo(200);
        assertThat(created.body()).contains("第一个会话");
        String id = extractId(created.body());

        HttpResponse<String> listed = send("GET", "/api/conversations", cookie, null);
        assertThat(listed.body()).contains(id).contains("第一个会话");

        HttpResponse<String> renamed =
                send("PATCH", "/api/conversations/" + id, cookie, "{\"title\":\"改名了\"}");
        assertThat(renamed.body()).contains("改名了");

        HttpResponse<String> deleted = send("DELETE", "/api/conversations/" + id, cookie, null);
        assertThat(deleted.statusCode()).isEqualTo(204);
        assertThat(send("GET", "/api/conversations/" + id, cookie, null).statusCode())
                .isEqualTo(400);
    }

    @Test
    @DisplayName("新会话的标题会取第一条用户消息")
    void autoTitleFromFirstMessage() throws Exception {
        String cookie = sessionCookie();
        HttpResponse<String> created = send("POST", "/api/conversations", cookie, "{}");
        String id = extractId(created.body());

        conversationService.appendUserMessage(id, "帮我总结一下这段代码的意图，谢谢");

        assertThat(send("GET", "/api/conversations/" + id, cookie, null).body())
                .contains("帮我总结一下这段代码的意图");
        assertThat(send("GET", "/api/conversations/" + id + "/messages", cookie, null).body())
                .contains("\"role\":\"USER\"");
    }

    private static String extractId(String json) {
        int index = json.indexOf("\"id\":\"");
        int start = index + 6;
        int end = json.indexOf('"', start);
        return json.substring(start, end);
    }
}
