package io.github.beforeg.a1ex.app.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.app.security.LocalAccessGuard;
import io.github.beforeg.a1ex.infra.memory.MemoryKind;
import io.github.beforeg.a1ex.infra.memory.MemoryRepository;
import io.github.beforeg.a1ex.infra.memory.MemoryStatus;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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

/** 记忆接口：列表、确认、拒绝、删除、开关。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("记忆接口")
class MemoryApiTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();

    @Value("${local.server.port}")
    private int port;

    @Autowired private LocalAccessGuard guard;
    @Autowired private MemoryRepository memories;

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-memory-api-test-");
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
                    // 交给系统临时目录清理
                }
            }
        } catch (IOException ignored) {
            // 忽略
        }
    }

    @Test
    @DisplayName("列表返回全部记忆和开关状态")
    void listsMemories() throws Exception {
        String cookie = sessionCookie();
        String pendingId = memories.savePending(MemoryKind.PREFERENCE, "用户喜欢简洁的回答");
        String confirmedId = memories.savePending(MemoryKind.FACT, "用户在做 Java 项目");
        memories.confirm(confirmedId);

        String body = get(cookie, "/api/memories").body();

        assertThat(body)
                .contains("\"enabled\":true")
                .contains(pendingId)
                .contains(confirmedId)
                .contains("\"status\":\"pending\"")
                .contains("\"status\":\"confirmed\"")
                .contains("用户喜欢简洁的回答");

        // 清理，避免影响其它用例的列表断言
        memories.delete(pendingId);
        memories.delete(confirmedId);
    }

    @Test
    @DisplayName("确认、拒绝、删除分别改变状态；不存在或非待确认给 400")
    void updatesStatus() throws Exception {
        String cookie = sessionCookie();
        String confirmId = memories.savePending(MemoryKind.PREFERENCE, "用户喜欢先看结论");
        String rejectId = memories.savePending(MemoryKind.FACT, "用户住在火星");

        assertThat(post(cookie, "/api/memories/" + confirmId + "/confirm").body())
                .contains("\"status\":\"confirmed\"");
        assertThat(memories.find(confirmId).orElseThrow().status())
                .isEqualTo(MemoryStatus.CONFIRMED);
        assertThat(post(cookie, "/api/memories/" + rejectId + "/reject").body())
                .contains("\"status\":\"rejected\"");
        assertThat(memories.find(rejectId).orElseThrow().status()).isEqualTo(MemoryStatus.REJECTED);

        assertThat(post(cookie, "/api/memories/" + confirmId + "/confirm").statusCode())
                .isEqualTo(400);
        assertThat(post(cookie, "/api/memories/does-not-exist/confirm").statusCode())
                .isEqualTo(400);

        assertThat(delete(cookie, "/api/memories/" + confirmId).body())
                .contains("\"deleted\":true");
        assertThat(memories.find(confirmId)).isEmpty();
        assertThat(delete(cookie, "/api/memories/" + confirmId).statusCode()).isEqualTo(400);

        memories.delete(rejectId);
    }

    @Test
    @DisplayName("总开关默认开启，保存后立刻生效；缺字段 400")
    void togglesSwitch() throws Exception {
        String cookie = sessionCookie();
        assertThat(get(cookie, "/api/memories/settings").body()).contains("\"enabled\":true");

        assertThat(putJson(cookie, "{\"enabled\":false}").body()).contains("\"enabled\":false");
        assertThat(get(cookie, "/api/memories/settings").body()).contains("\"enabled\":false");

        assertThat(putJson(cookie, "{\"enabled\":true}").body()).contains("\"enabled\":true");
        assertThat(putJson(cookie, "{}").statusCode()).isEqualTo(400);
    }

    private HttpResponse<String> get(String cookie, String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri(path)).header("Cookie", cookie).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String cookie, String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri(path))
                        .header("Cookie", cookie)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> delete(String cookie, String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri(path)).header("Cookie", cookie).DELETE().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> putJson(String cookie, String body) throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri("/api/memories/settings"))
                        .header("Cookie", cookie)
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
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
