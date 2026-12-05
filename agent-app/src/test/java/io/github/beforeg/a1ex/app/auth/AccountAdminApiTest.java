package io.github.beforeg.a1ex.app.auth;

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

/** 账号设置与管理员操作：改密码、用户列表、停用/启用、重置密码、每账号 API Key 隔离。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("账号与管理员")
class AccountAdminApiTest {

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
            return Files.createTempDirectory("a1ex-account-test-");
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
    @DisplayName("管理员能看到用户列表；普通用户访问返回 403")
    void listsUsersAndRejectsNonAdmin() throws Exception {
        Account admin = register("boss", "admin-password-1");
        Account user = register("member", "member-password-1");

        HttpResponse<String> list = get(admin.cookie(), "/api/admin/users");
        assertThat(list.statusCode()).isEqualTo(200);
        assertThat(list.body()).contains("boss").contains("member").contains("\"role\":\"admin\"");

        assertThat(get(user.cookie(), "/api/admin/users").statusCode()).isEqualTo(403);
    }

    @Test
    @Order(2)
    @DisplayName("管理员停用账号后，该账号被踢下线且无法登录；重新启用后恢复")
    void disablesAndEnablesAccount() throws Exception {
        Account admin = adminAccount();
        Account user = register("banned", "member-password-1");
        String userId = userIdOf(admin.cookie(), "banned");

        assertThat(
                        patch(
                                        admin.cookie(),
                                        "/api/admin/users/" + userId + "/enabled",
                                        "{\"enabled\":false}")
                                .statusCode())
                .isEqualTo(200);
        assertThat(get(user.cookie(), "/api/auth/me").statusCode()).isEqualTo(401);
        assertThat(login("banned", "member-password-1").statusCode()).isEqualTo(401);

        assertThat(
                        patch(
                                        admin.cookie(),
                                        "/api/admin/users/" + userId + "/enabled",
                                        "{\"enabled\":true}")
                                .statusCode())
                .isEqualTo(200);
        assertThat(login("banned", "member-password-1").statusCode()).isEqualTo(200);
    }

    @Test
    @Order(3)
    @DisplayName("管理员不能停用自己，也不能停用最后一个管理员")
    void protectsLastAdmin() throws Exception {
        Account admin = adminAccount();
        String adminId = userIdOf(admin.cookie(), "boss");

        assertThat(
                        patch(
                                        admin.cookie(),
                                        "/api/admin/users/" + adminId + "/enabled",
                                        "{\"enabled\":false}")
                                .statusCode())
                .isEqualTo(400);
    }

    @Test
    @Order(4)
    @DisplayName("改密码：原密码错误 401；成功后旧会话失效，新密码可登录")
    void changesOwnPassword() throws Exception {
        Account user = register("selfpwd", "old-password-123");

        assertThat(
                        post(
                                        user.cookie(),
                                        "/api/account/password",
                                        "{\"oldPassword\":\"wrong-password\",\"newPassword\":\"new-password-456\"}")
                                .statusCode())
                .isEqualTo(401);
        assertThat(
                        post(
                                        user.cookie(),
                                        "/api/account/password",
                                        "{\"oldPassword\":\"old-password-123\",\"newPassword\":\"new-password-456\"}")
                                .statusCode())
                .isEqualTo(200);
        assertThat(get(user.cookie(), "/api/auth/me").statusCode()).isEqualTo(401);
        assertThat(login("selfpwd", "old-password-123").statusCode()).isEqualTo(401);
        assertThat(login("selfpwd", "new-password-456").statusCode()).isEqualTo(200);
    }

    @Test
    @Order(5)
    @DisplayName("管理员重置密码后目标账号旧密码失效；每账号 API Key 互不影响")
    void resetsPasswordAndIsolatesApiKeys() throws Exception {
        Account admin = adminAccount();
        Account user = register("resetme", "member-password-1");
        assertThat(user.cookie()).isNotBlank();
        String userId = userIdOf(admin.cookie(), "resetme");

        assertThat(
                        post(
                                        admin.cookie(),
                                        "/api/admin/users/" + userId + "/password",
                                        "{\"newPassword\":\"reset-password-789\"}")
                                .statusCode())
                .isEqualTo(200);
        assertThat(login("resetme", "member-password-1").statusCode()).isEqualTo(401);
        HttpResponse<String> relogin = login("resetme", "reset-password-789");
        assertThat(relogin.statusCode()).isEqualTo(200);
        String userCookie =
                relogin.headers().allValues("set-cookie").stream()
                        .filter(value -> value.startsWith("a1ex_session="))
                        .findFirst()
                        .orElseThrow()
                        .split(";", 2)[0];

        // 每账号 API Key：管理员没配，用户配了，互相看不到
        assertThat(get(admin.cookie(), "/api/settings").body())
                .contains("\"apiKeyConfigured\":false");
        assertThat(
                        put(
                                        userCookie,
                                        "/api/settings/api-key",
                                        "{\"apiKey\":\"sk-user-secret-1234\"}")
                                .statusCode())
                .isEqualTo(200);
        assertThat(get(userCookie, "/api/settings").body()).contains("\"apiKeyConfigured\":true");
        assertThat(get(admin.cookie(), "/api/settings").body())
                .contains("\"apiKeyConfigured\":false");
    }

    private record Account(String cookie) {}

    /** 复用第一个管理员账号（第一个注册的 boss）。 */
    private Account adminAccount() throws Exception {
        HttpResponse<String> login = login("boss", "admin-password-1");
        assertThat(login.statusCode()).isEqualTo(200);
        String cookie =
                login.headers().allValues("set-cookie").stream()
                        .filter(value -> value.startsWith("a1ex_session="))
                        .findFirst()
                        .orElseThrow()
                        .split(";", 2)[0];
        return new Account(cookie);
    }

    private Account register(String username, String password) throws Exception {
        HttpResponse<String> response =
                post(
                        null,
                        "/api/auth/register",
                        "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}");
        assertThat(response.statusCode()).isEqualTo(200);
        String cookie =
                response.headers().allValues("set-cookie").stream()
                        .filter(value -> value.startsWith("a1ex_session="))
                        .findFirst()
                        .orElseThrow()
                        .split(";", 2)[0];
        return new Account(cookie);
    }

    private HttpResponse<String> login(String username, String password) throws Exception {
        return post(
                null,
                "/api/auth/login",
                "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}");
    }

    /** 从管理员用户列表里找目标账号的 id。 */
    private String userIdOf(String adminCookie, String username) throws Exception {
        String body = get(adminCookie, "/api/admin/users").body();
        String marker = "\"username\":\"" + username + "\"";
        int at = body.indexOf(marker);
        assertThat(at).isGreaterThanOrEqualTo(0);
        int idStart = body.lastIndexOf("\"id\":\"", at) + 6;
        return body.substring(idStart, body.indexOf('"', idStart));
    }

    private HttpResponse<String> get(String cookie, String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri(path)).header("Cookie", cookie).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String cookie, String path, String body) throws Exception {
        return send(cookie, path, "POST", body);
    }

    private HttpResponse<String> put(String cookie, String path, String body) throws Exception {
        return send(cookie, path, "PUT", body);
    }

    private HttpResponse<String> patch(String cookie, String path, String body) throws Exception {
        return send(cookie, path, "PATCH", body);
    }

    private HttpResponse<String> send(String cookie, String path, String method, String body)
            throws Exception {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(uri(path))
                        .header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) {
            builder.header("Cookie", cookie);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
