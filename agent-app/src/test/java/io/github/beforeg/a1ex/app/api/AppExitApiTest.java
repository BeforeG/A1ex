package io.github.beforeg.a1ex.app.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import io.github.beforeg.a1ex.app.lifecycle.ExitService;
import io.github.beforeg.a1ex.app.security.LocalAccessGuard;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** 退出应用接口：没有会话时被拦，带会话时通知退出服务。用 Mock 的 ExitService，避免真的把测试进程关掉。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("退出应用接口")
class AppExitApiTest {

    private static final Path CONFIG_ROOT = createTemporaryConfigRoot();

    @Value("${local.server.port}")
    private int port;

    @Autowired private LocalAccessGuard guard;

    @MockitoBean private ExitService exitService;

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static Path createTemporaryConfigRoot() {
        try {
            return Files.createTempDirectory("a1ex-exit-test-");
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
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 交给系统临时目录清理
                }
            }
        }
    }

    @Test
    @DisplayName("没有会话 Cookie 时被拒绝，不触发退出")
    void rejectsWithoutSession() throws Exception {
        HttpResponse<String> response = post("", null);

        assertThat(response.statusCode()).isEqualTo(401);
        verify(exitService, times(0)).exitAsync();
    }

    @Test
    @DisplayName("带会话时返回 exiting 并调用退出服务，重复请求也无副作用")
    void schedulesExit() throws Exception {
        String cookie = sessionCookie();

        HttpResponse<String> first = post(cookie, null);
        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(first.body()).contains("\"exiting\":true");

        HttpResponse<String> second = post(cookie, null);
        assertThat(second.statusCode()).isEqualTo(200);
        verify(exitService, times(2)).exitAsync();
    }

    private HttpResponse<String> post(String cookie, String body) throws Exception {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/app/exit"))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body == null ? "{}" : body));
        if (!cookie.isEmpty()) {
            builder.header("Cookie", cookie);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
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
