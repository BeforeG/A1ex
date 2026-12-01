package io.github.beforeg.a1ex.app.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.infra.config.BootstrapConfigStore;
import io.github.beforeg.a1ex.infra.model.ConnectionStatus;
import io.github.beforeg.a1ex.infra.security.ApiKeyStore;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 设置页接口的集成测试：走真实 HTTP，并且先换会话 Cookie。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("设置接口")
class SettingsApiTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();

    @Value("${local.server.port}")
    private int port;

    @Autowired private ApiKeyStore apiKeyStore;

    @Autowired private BootstrapConfigStore bootstrapConfigStore;

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-settings-test-");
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

    @BeforeEach
    void resetKey() {
        apiKeyStore.clear();
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** 用启动令牌换会话 Cookie。 */
    private String sessionCookie() throws Exception {
        HttpResponse<String> auth =
                send(
                        HttpRequest.newBuilder(uri("/auth?token=" + guardToken()))
                                .timeout(Duration.ofSeconds(10))
                                .GET());
        assertThat(auth.statusCode()).isEqualTo(302);
        return auth.headers().allValues("set-cookie").stream()
                .filter(value ->
                        value.startsWith(ApiKeyStore.class.getSimpleName() + "=")
                                || value.startsWith("a1ex_session="))
                .findFirst()
                .orElseThrow()
                .split(";", 2)[0];
    }

    @Autowired private io.github.beforeg.a1ex.app.security.LocalAccessGuard guard;

    private String guardToken() {
        return guard.launchToken();
    }

    private HttpResponse<String> getJson(String path, String cookie) throws Exception {
        return send(
                HttpRequest.newBuilder(uri(path))
                        .timeout(Duration.ofSeconds(10))
                        .header("Cookie", cookie)
                        .GET());
    }

    private HttpResponse<String> putJson(String path, String cookie, String body) throws Exception {
        return send(
                HttpRequest.newBuilder(uri(path))
                        .timeout(Duration.ofSeconds(10))
                        .header("Cookie", cookie)
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)));
    }

    private HttpResponse<String> postJson(String path, String cookie, String body)
            throws Exception {
        return send(
                HttpRequest.newBuilder(uri(path))
                        .timeout(Duration.ofSeconds(10))
                        .header("Cookie", cookie)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("没有会话时 401")
    void requiresSession() throws Exception {
        HttpResponse<String> response =
                send(
                        HttpRequest.newBuilder(uri("/api/settings"))
                                .timeout(Duration.ofSeconds(10))
                                .GET());

        assertThat(response.statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("默认设置：DeepSeek 地址、模型名、未配置 Key")
    void showsDefaults() throws Exception {
        HttpResponse<String> response = getJson("/api/settings", sessionCookie());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .contains("https://api.deepseek.com")
                .contains("deepseek-flash")
                .contains("\"apiKeyConfigured\":false")
                .doesNotContain("sk-");
    }

    @Test
    @DisplayName("保存模型设置后能读回")
    void savesModel() throws Exception {
        String cookie = sessionCookie();

        HttpResponse<String> saved =
                putJson(
                        "/api/settings/model",
                        cookie,
                        "{\"baseUrl\":\"https://example.com/v1/\",\"modelName\":\"my-model\"}");

        assertThat(saved.statusCode()).isEqualTo(200);
        assertThat(saved.body()).contains("https://example.com/v1").contains("my-model");
        assertThat(getJson("/api/settings", cookie).body()).contains("my-model");
    }

    @Test
    @DisplayName("接口地址必须是 http(s)，否则 400")
    void rejectsBadModelUrl() throws Exception {
        HttpResponse<String> response =
                putJson(
                        "/api/settings/model",
                        sessionCookie(),
                        "{\"baseUrl\":\"ftp://x\",\"modelName\":\"m\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("http://");
    }

    @Test
    @DisplayName("保存 Key 后只返回掩码，响应里没有明文")
    void masksKeyInResponse() throws Exception {
        String cookie = sessionCookie();
        String key = "sk-1234567890abcdefghijklmn";

        HttpResponse<String> saved =
                putJson("/api/settings/api-key", cookie, "{\"apiKey\":\"" + key + "\"}");

        assertThat(saved.statusCode()).isEqualTo(200);
        assertThat(saved.body()).contains("\"apiKeyConfigured\":true").doesNotContain(key);
        assertThat(saved.body()).contains("sk-1…klmn");
        assertThat(apiKeyStore.read()).contains(key);
        assertThat(Files.readString(apiKeyStore.file(), StandardCharsets.UTF_8)).contains(key);
    }

    @Test
    @DisplayName("删除 Key 后回到未配置")
    void clearsKey() throws Exception {
        String cookie = sessionCookie();
        putJson("/api/settings/api-key", cookie, "{\"apiKey\":\"sk-abcdefghijklmnop\"}");

        HttpResponse<String> cleared =
                send(
                        HttpRequest.newBuilder(uri("/api/settings/api-key"))
                                .timeout(Duration.ofSeconds(10))
                                .header("Cookie", cookie)
                                .DELETE());

        assertThat(cleared.statusCode()).isEqualTo(200);
        assertThat(cleared.body()).contains("\"apiKeyConfigured\":false");
        assertThat(apiKeyStore.isConfigured()).isFalse();
    }

    @Test
    @DisplayName("没填 Key 时测试连接返回「没填」而不是去打网络")
    void testConnectionWithoutKey() throws Exception {
        HttpResponse<String> response =
                postJson("/api/settings/test-connection", sessionCookie(), "{}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains(ConnectionStatus.MISSING_KEY.name());
    }

    @Test
    @DisplayName("工作区可以加入和移除，数据目录本身会被拒绝")
    void managesWorkspaces() throws Exception {
        String cookie = sessionCookie();
        Path workspace = Files.createDirectories(CONFIG_ROOT.resolve("我的 工作区"));

        HttpResponse<String> added =
                postJson(
                        "/api/settings/workspaces",
                        cookie,
                        "{\"path\":\"" + escape(workspace) + "\"}");
        assertThat(added.statusCode()).isEqualTo(200);
        assertThat(added.body()).contains(workspace.getFileName().toString());

        HttpResponse<String> rejected =
                postJson(
                        "/api/settings/workspaces",
                        cookie,
                        "{\"path\":\""
                                + escape(CONFIG_ROOT.resolve(".a1ex").resolve("data"))
                                + "\"}");
        assertThat(rejected.statusCode()).isEqualTo(400);
        assertThat(rejected.body()).contains("数据目录");

        HttpResponse<String> removed =
                postJson(
                        "/api/settings/workspaces/remove",
                        cookie,
                        "{\"path\":\"" + escape(workspace) + "\"}");
        assertThat(removed.statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("浏览目录默认从用户主目录开始，能列出子目录")
    void browsesDirectories() throws Exception {
        String cookie = sessionCookie();
        Path parent = Files.createDirectories(CONFIG_ROOT.resolve("浏览测试"));
        Files.createDirectories(parent.resolve("子目录 A"));

        HttpResponse<String> response =
                getJson(
                        "/api/settings/directories?path="
                                + java.net.URLEncoder.encode(
                                        escape(parent), StandardCharsets.UTF_8),
                        cookie);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("子目录 A").contains("directories");
    }

    @Test
    @DisplayName("更换数据目录会改写 bootstrap.json，并要求重启生效")
    void switchesDataDirectory() throws Exception {
        String cookie = sessionCookie();
        Path current = CONFIG_ROOT.resolve(".a1ex").resolve("data");
        Files.createDirectories(current);
        Files.writeString(current.resolve("agent.db"), "sqlite");
        Path target = CONFIG_ROOT.resolve("新 数据目录");

        HttpResponse<String> response =
                postJson(
                        "/api/settings/data-directory",
                        cookie,
                        "{\"path\":\"" + escape(target) + "\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"restartRequired\":true");
        assertThat(bootstrapConfigStore.readDataDir())
                .contains(target.toAbsolutePath().normalize());
        assertThat(target.resolve("agent.db")).exists();
    }

    private static String escape(Path path) {
        return path.toAbsolutePath().normalize().toString().replace("\\", "\\\\");
    }
}
