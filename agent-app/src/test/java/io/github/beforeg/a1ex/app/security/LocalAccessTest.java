package io.github.beforeg.a1ex.app.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 真实 HTTP 服务的访问控制测试。
 *
 * <p>错误的 Host 与 Origin 用裸 Socket 发，因为 JDK 的 HttpClient 不允许设置这两个受限头。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "a1ex.security.extra-origins=http://127.0.0.1:5173")
@DisplayName("本地访问控制")
class LocalAccessTest {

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
            return Files.createTempDirectory("a1ex-access-test-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void configDir(DynamicPropertyRegistry registry) {
        registry.add("a1ex.config-dir", () -> CONFIG_ROOT.resolve(".a1ex").toString());
    }

    private HttpResponse<String> get(String path, String cookie) throws Exception {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .timeout(Duration.ofSeconds(10))
                        .GET();
        if (cookie != null) {
            builder.header("Cookie", cookie);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String rawRequest(String requestText) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(5000);
            socket.getOutputStream().write(requestText.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Optional<String> sessionCookieOf(HttpResponse<String> response) {
        return response.headers().allValues("set-cookie").stream()
                .filter(value -> value.startsWith(LocalAccessGuard.SESSION_COOKIE + "="))
                .findFirst();
    }

    @Test
    @DisplayName("没有会话 Cookie 访问首页被拒绝，并提示用启动链接")
    void rejectsWithoutCookie() throws Exception {
        HttpResponse<String> response = get("/", null);

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body()).contains("令牌");
    }

    @Test
    @DisplayName("健康检查不需要令牌")
    void healthNeedsNoToken() throws Exception {
        assertThat(get("/api/health", null).statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("Host 不是本机地址时拒绝")
    void rejectsForeignHost() throws IOException {
        String response =
                rawRequest(
                        "GET /api/health HTTP/1.1\r\nHost: evil.example\r\nConnection: close\r\n\r\n");

        assertThat(response).startsWith("HTTP/1.1 403");
    }

    @Test
    @DisplayName("Origin 不是本机来源时拒绝")
    void rejectsForeignOrigin() throws IOException {
        String response =
                rawRequest(
                        "GET /api/health HTTP/1.1\r\nHost: 127.0.0.1:"
                                + port
                                + "\r\nOrigin: http://evil.example\r\nConnection: close\r\n\r\n");

        assertThat(response).startsWith("HTTP/1.1 403");
    }

    @Test
    @DisplayName("错误令牌换取会话被拒绝")
    void rejectsWrongToken() throws Exception {
        assertThat(get("/auth?token=wrong-token", null).statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("配置里的开发来源（Vite 5173）被放行")
    void allowsConfiguredDevOrigin() throws IOException {
        String response =
                rawRequest(
                        "GET /api/health HTTP/1.1\r\nHost: 127.0.0.1:"
                                + port
                                + "\r\nOrigin: http://127.0.0.1:5173\r\nConnection: close\r\n\r\n");

        assertThat(response).startsWith("HTTP/1.1 200");
    }

    @Test
    @DisplayName("正确令牌换取 HttpOnly + SameSite=Strict 的会话 Cookie 并跳转首页")
    void exchangesTokenForCookie() throws Exception {
        HttpResponse<String> response = get("/auth?token=" + guard.launchToken(), null);

        assertThat(response.statusCode()).isEqualTo(302);
        assertThat(response.headers().firstValue("location")).contains("/");
        String cookie = sessionCookieOf(response).orElseThrow();
        assertThat(cookie).contains("HttpOnly").contains("SameSite=Strict").contains("Path=/");
    }

    @Test
    @DisplayName("带会话 Cookie 可以访问首页，静态资源也放行")
    void allowsWithSessionCookie() throws Exception {
        String cookie =
                sessionCookieOf(get("/auth?token=" + guard.launchToken(), null)).orElseThrow();
        String cookiePair = cookie.split(";", 2)[0];

        HttpResponse<String> home = get("/", cookiePair);

        assertThat(home.statusCode()).isEqualTo(200);
        assertThat(home.body()).contains("id=\"app\"");
        assertThat(home.headers().firstValue("x-frame-options")).contains("DENY");
        assertThat(get("/assets/not-exist.js", cookiePair).statusCode()).isNotEqualTo(401);
    }

    @Test
    @DisplayName("伪造的会话 Cookie 无效")
    void rejectsForgedCookie() throws Exception {
        assertThat(get("/", LocalAccessGuard.SESSION_COOKIE + "=forged").statusCode())
                .isEqualTo(401);
    }

    @Test
    @DisplayName("启动链接只打印给本机控制台：令牌是随机且足够长的")
    void launchTokenIsRandom() {
        assertThat(new LocalAccessGuard().launchToken())
                .hasSizeGreaterThanOrEqualTo(40)
                .isNotEqualTo(new LocalAccessGuard().launchToken());
    }

    @Test
    @DisplayName("数据目录落在临时配置目录里，不动用户家目录")
    void usesTemporaryConfigDir() {
        assertThat(CONFIG_ROOT.resolve(".a1ex").resolve("data").resolve("agent.db"))
                .isRegularFile();
    }
}
