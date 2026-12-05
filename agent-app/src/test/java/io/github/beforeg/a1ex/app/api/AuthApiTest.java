package io.github.beforeg.a1ex.app.api;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 注册、登录、登出、会话与限流。第一个注册的账号自动成为管理员。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("账号接口")
class AuthApiTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();

    @Value("${local.server.port}")
    private int port;

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-auth-test-");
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
    @Order(1)
    @DisplayName("第一个注册的账号是管理员，注册后自动登录，me 可以拿到角色")
    void firstAccountIsAdmin() throws Exception {
        HttpResponse<String> response = register("adminfirst", "password-12345", "管理员");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"role\":\"admin\"").contains("\"firstAdmin\":true");
        String cookie = cookieOf(response);
        HttpResponse<String> me = get("/api/auth/me", cookie);
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(me.body()).contains("adminfirst").contains("\"role\":\"admin\"");
    }

    @Test
    @Order(2)
    @DisplayName("之后注册的是普通用户，显示名可以省略")
    void laterAccountIsUser() throws Exception {
        HttpResponse<String> response = register("normaluser", "password-12345", null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"role\":\"user\"").contains("\"firstAdmin\":false");
    }

    @Test
    @Order(3)
    @DisplayName("用户名重复、密码太短、用户名不合法都返回 400")
    void rejectsInvalidRegistration() throws Exception {
        assertThat(register("adminfirst", "password-12345", null).statusCode()).isEqualTo(400);
        assertThat(register("shortpwd", "1234567", null).statusCode()).isEqualTo(400);
        assertThat(register("ab", "password-12345", null).statusCode()).isEqualTo(400);
        assertThat(register("bad name", "password-12345", null).statusCode()).isEqualTo(400);
    }

    @Test
    @Order(4)
    @DisplayName("密码错误 401；登录成功拿到新会话；登出后 me 401")
    void loginAndLogout() throws Exception {
        HttpResponse<String> wrong = login("adminfirst", "wrong-password");
        assertThat(wrong.statusCode()).isEqualTo(401);

        HttpResponse<String> ok = login("adminfirst", "password-12345");
        assertThat(ok.statusCode()).isEqualTo(200);
        String cookie = cookieOf(ok);
        assertThat(get("/api/auth/me", cookie).statusCode()).isEqualTo(200);

        assertThat(post("/api/auth/logout", cookie, "{}").statusCode()).isEqualTo(200);
        assertThat(get("/api/auth/me", cookie).statusCode()).isEqualTo(401);
    }

    @Test
    @Order(5)
    @DisplayName("没有会话访问业务接口返回 401；登录连续失败会被限流（429）")
    void requiresSessionAndRateLimits() throws Exception {
        assertThat(get("/api/settings", null).statusCode()).isEqualTo(401);

        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(login("adminfirst", "still-wrong").statusCode()).isEqualTo(401);
        }
        assertThat(login("adminfirst", "password-12345").statusCode()).isEqualTo(429);
    }

    private HttpResponse<String> register(String username, String password, String displayName)
            throws Exception {
        String body =
                "{\"username\":\""
                        + username
                        + "\",\"password\":\""
                        + password
                        + "\""
                        + (displayName == null ? "" : ",\"displayName\":\"" + displayName + "\"")
                        + "}";
        return post("/api/auth/register", null, body);
    }

    private HttpResponse<String> login(String username, String password) throws Exception {
        return post(
                "/api/auth/login",
                null,
                "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}");
    }

    private HttpResponse<String> post(String path, String cookie, String body) throws Exception {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(uri(path))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) {
            builder.header("Cookie", cookie);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path, String cookie) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path)).GET();
        if (cookie != null) {
            builder.header("Cookie", cookie);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String cookieOf(HttpResponse<String> response) {
        return response.headers().allValues("set-cookie").stream()
                .filter(value -> value.startsWith("a1ex_session="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("响应里没有会话 Cookie"))
                .split(";", 2)[0];
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
