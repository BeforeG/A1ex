package io.github.beforeg.a1ex.app.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.app.security.LocalAccessGuard;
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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 知识库接口：上传 → 后台导入 → 进度 → 文档列表 → 删除。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("知识库接口")
class KnowledgeApiTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();

    @Value("${local.server.port}")
    private int port;

    @Autowired private LocalAccessGuard guard;

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-knowledge-test-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void configDir(DynamicPropertyRegistry registry) {
        registry.add("a1ex.config-dir", () -> CONFIG_ROOT.resolve(".a1ex").toString());
    }

    @AfterAll
    static void cleanUp() throws IOException {
        try (var walk = Files.walk(CONFIG_ROOT)) {
            for (Path path : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 文件可能仍被占用，留给系统临时目录清理
                }
            }
        }
    }

    @Test
    @DisplayName("上传 TXT 后能轮询到进度、出现在列表里，然后删除")
    void importsAndDeletesDocument() throws Exception {
        String cookie = sessionCookie();

        HttpResponse<String> upload =
                send(
                        cookie,
                        "/api/knowledge/import",
                        "multipart/form-data; boundary=" + BOUNDARY,
                        multipart("笔记.txt", "第一段内容\n\n第二段内容".getBytes(StandardCharsets.UTF_8)));
        assertThat(upload.statusCode()).isEqualTo(200);
        assertThat(upload.body()).contains("jobId");
        String jobId = extract(upload.body(), "jobId");

        String progress = awaitFinished(cookie, jobId);
        assertThat(progress).contains("\"finished\":true").contains("IMPORTED");

        HttpResponse<String> documents = get(cookie, "/api/knowledge/documents");
        assertThat(documents.body()).contains("笔记").contains("\"chunkCount\":1");
        String documentId = extract(documents.body(), "id");

        // 向量已随导入落库并载入内存索引，用的是本地 bge-small-zh-v1.5（512 维）
        assertThat(get(cookie, "/api/knowledge/status").body())
                .contains("\"documents\":1")
                .contains("\"chunks\":1")
                .contains("\"indexedChunks\":1")
                .contains("\"chunksWithoutEmbedding\":0")
                .contains("\"dimension\":512");

        HttpResponse<String> deleted =
                client.send(
                        HttpRequest.newBuilder(uri("/api/knowledge/documents/" + documentId))
                                .header("Cookie", cookie)
                                .DELETE()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(deleted.statusCode()).isEqualTo(200);
        assertThat(deleted.body()).contains("\"deleted\":true").contains("\"removedChunks\":1");

        assertThat(get(cookie, "/api/knowledge/documents").body()).contains("[]");
        assertThat(get(cookie, "/api/knowledge/status").body())
                .contains("\"documents\":0")
                .contains("\"chunks\":0")
                .contains("\"indexedChunks\":0");
    }

    @Test
    @DisplayName("不支持的文件只记失败，不影响接口")
    void unsupportedFileFailsWithoutBreakingImport() throws Exception {
        String cookie = sessionCookie();

        HttpResponse<String> upload =
                send(
                        cookie,
                        "/api/knowledge/import",
                        "multipart/form-data; boundary=" + BOUNDARY,
                        multipart("图片.png", new byte[] {1, 2, 3}));
        String jobId = extract(upload.body(), "jobId");

        String progress = awaitFinished(cookie, jobId);

        assertThat(progress).contains("\"finished\":true").contains("FAILED").contains("不支持");
    }

    @Test
    @DisplayName("知识库开关默认开启，能关闭再打开；缺字段返回 400")
    void switchIsPersisted() throws Exception {
        String cookie = sessionCookie();
        assertThat(get(cookie, "/api/knowledge/settings").body()).contains("\"enabled\":true");

        HttpResponse<String> disabled = putJson(cookie, "{\"enabled\":false}");
        assertThat(disabled.statusCode()).isEqualTo(200);
        assertThat(disabled.body()).contains("\"enabled\":false");
        assertThat(get(cookie, "/api/knowledge/settings").body()).contains("\"enabled\":false");

        HttpResponse<String> enabled = putJson(cookie, "{\"enabled\":true}");
        assertThat(enabled.body()).contains("\"enabled\":true");

        HttpResponse<String> missing = putJson(cookie, "{}");
        assertThat(missing.statusCode()).isEqualTo(400);
    }

    private HttpResponse<String> putJson(String cookie, String body) throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri("/api/knowledge/settings"))
                        .header("Cookie", cookie)
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static final String BOUNDARY = "----a1ex-test-boundary";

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

    private String awaitFinished(String cookie, String jobId) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            String body = get(cookie, "/api/knowledge/import/" + jobId).body();
            if (body.contains("\"finished\":true")) {
                return body;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("导入任务没有在 20 秒内结束：" + jobId);
    }

    private HttpResponse<String> get(String cookie, String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri(path)).header("Cookie", cookie).GET().build(),
                HttpResponse.BodyHandlers.ofString());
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

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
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

    /** 从简单的 JSON 里取第一个指定字段的字符串值。 */
    private static String extract(String json, String field) {
        String marker = "\"" + field + "\":\"";
        int start = json.indexOf(marker);
        if (start < 0) {
            throw new AssertionError("响应里没有字段 " + field + "：" + json);
        }
        start += marker.length();
        int end = json.indexOf('"', start);
        return json.substring(start, end);
    }
}
