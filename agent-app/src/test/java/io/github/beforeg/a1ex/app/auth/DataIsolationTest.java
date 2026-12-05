package io.github.beforeg.a1ex.app.auth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.infra.db.UserContext;
import io.github.beforeg.a1ex.infra.memory.MemoryKind;
import io.github.beforeg.a1ex.infra.memory.MemoryRepository;
import java.io.ByteArrayOutputStream;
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

/** 跨账号隔离：对话、知识库、记忆、定时任务互不可见（每个账号一个 SQLite 库）。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("账号数据隔离")
class DataIsolationTest {

    private static final String BOUNDARY = "----a1ex-isolation-boundary";

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();

    @Value("${local.server.port}")
    private int port;

    @Autowired private MemoryRepository memories;

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-isolation-test-");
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
    @DisplayName("两个账号的对话、知识库、记忆、定时任务互相看不到")
    void separatesAccounts() throws Exception {
        Account a = register("alice", "admin-password-1");
        Account b = register("bob", "user-password-2");
        assertThat(a.cookie()).isNotEqualTo(b.cookie());

        // 对话
        String conversationA = field(createConversation(a.cookie()), "id");
        assertThat(listJson(a.cookie(), "/api/conversations")).contains(conversationA);
        assertThat(listJson(b.cookie(), "/api/conversations")).doesNotContain(conversationA);
        assertThat(get(b.cookie(), "/api/conversations/" + conversationA).statusCode())
                .isEqualTo(400);

        // 知识库：A 导入一篇文档，B 看不到
        HttpResponse<String> upload =
                send(
                        a.cookie(),
                        "/api/knowledge/import",
                        "multipart/form-data; boundary=" + BOUNDARY,
                        multipart("私有笔记.txt", "这是 Alice 的私有笔记内容".getBytes(StandardCharsets.UTF_8)));
        assertThat(upload.statusCode()).isEqualTo(200);
        String jobId = field(upload.body(), "jobId");
        awaitImport(a.cookie(), jobId);
        assertThat(listJson(a.cookie(), "/api/knowledge/documents")).contains("私有笔记");
        assertThat(listJson(b.cookie(), "/api/knowledge/documents")).doesNotContain("私有笔记");
        assertThat(listJson(b.cookie(), "/api/knowledge/status")).contains("\"documents\":0");

        // 记忆：直接以 B 的身份写一条，A 看不到
        UserContext.runAs(b.userId(), () -> memories.savePending(MemoryKind.FACT, "B 的私有记忆"));
        assertThat(listJson(a.cookie(), "/api/memories")).doesNotContain("B 的私有记忆");
        assertThat(listJson(b.cookie(), "/api/memories")).contains("B 的私有记忆");

        // 定时任务
        HttpResponse<String> task =
                sendJson(
                        a.cookie(),
                        "/api/scheduled-tasks",
                        "{\"name\":\"A 的任务\",\"prompt\":\"做点事\",\"schedule\":\"0 0 9 * * *\",\"timezone\":\"Asia/Shanghai\"}");
        assertThat(task.statusCode()).isEqualTo(200);
        assertThat(listJson(a.cookie(), "/api/scheduled-tasks")).contains("A 的任务");
        assertThat(listJson(b.cookie(), "/api/scheduled-tasks")).doesNotContain("A 的任务");

        // B 的库在 users/<b.userId>/agent.db，A（管理员）沿用中心库
        Path dataRoot = CONFIG_ROOT.resolve(".a1ex").resolve("data");
        assertThat(dataRoot.resolve("users").resolve(b.userId()).resolve("agent.db")).exists();
    }

    private record Account(String cookie, String userId) {}

    private Account register(String username, String password) throws Exception {
        HttpResponse<String> response =
                sendJson(
                        null,
                        "/api/auth/register",
                        "{\"username\":\""
                                + username
                                + "\",\"password\":\""
                                + password
                                + "\",\"displayName\":\""
                                + username
                                + "\"}");
        assertThat(response.statusCode()).isEqualTo(200);
        String cookie =
                response.headers().allValues("set-cookie").stream()
                        .filter(value -> value.startsWith("a1ex_session="))
                        .findFirst()
                        .orElseThrow()
                        .split(";", 2)[0];
        String userId = response.body();
        int marker = userId.indexOf("\"id\":\"");
        userId = userId.substring(marker + 6);
        userId = userId.substring(0, userId.indexOf('"'));
        return new Account(cookie, userId);
    }

    private String createConversation(String cookie) throws Exception {
        return sendJson(cookie, "/api/conversations", "{\"title\":\"A 的对话\"}").body();
    }

    private String listJson(String cookie, String path) throws Exception {
        return get(cookie, path).body();
    }

    private HttpResponse<String> get(String cookie, String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri(path)).header("Cookie", cookie).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sendJson(String cookie, String path, String body)
            throws Exception {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(uri(path))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) {
            builder.header("Cookie", cookie);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> send(String cookie, String path, String contentType, byte[] body)
            throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri(path))
                        .header("Cookie", cookie)
                        .header("Content-Type", contentType)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private void awaitImport(String cookie, String jobId) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            String body = get(cookie, "/api/knowledge/import/" + jobId).body();
            if (body.contains("\"finished\":true")) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("导入没有在 20 秒内结束");
    }

    private static byte[] multipart(String fileName, byte[] content) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        try {
            body.write(
                    ("--"
                                    + BOUNDARY
                                    + "\r\n"
                                    + "Content-Disposition: form-data; name=\"files\"; filename=\""
                                    + fileName
                                    + "\"\r\n"
                                    + "Content-Type: application/octet-stream\r\n\r\n")
                            .getBytes(StandardCharsets.UTF_8));
            body.write(content);
            body.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return body.toByteArray();
    }

    private static String field(String json, String name) {
        String marker = "\"" + name + "\":\"";
        int start = json.indexOf(marker);
        if (start < 0) {
            throw new AssertionError("响应里没有字段 " + name + "：" + json);
        }
        start += marker.length();
        return json.substring(start, json.indexOf('"', start));
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
