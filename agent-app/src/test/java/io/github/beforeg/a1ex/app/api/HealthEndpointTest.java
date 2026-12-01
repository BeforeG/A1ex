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
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 启动真实 HTTP 服务，验证健康检查接口可用（不依赖 MockMvc 等测试切片）。
 *
 * <p>配置目录指向临时目录，避免在真实的 {@code %USERPROFILE%\.a1ex} 里创建数据目录。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("健康检查接口")
class HealthEndpointTest {

    private static final Path CONFIG_DIR = createTemporaryConfigDir();

    @Value("${local.server.port}")
    private int port;

    private final HttpClient client =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private static Path createTemporaryConfigDir() {
        try {
            return Files.createTempDirectory("a1ex-health-test-").resolve(".a1ex");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void configDir(DynamicPropertyRegistry registry) {
        registry.add("a1ex.config-dir", CONFIG_DIR::toString);
    }

    @AfterAll
    static void cleanUp() throws IOException {
        Path base = CONFIG_DIR.getParent();
        if (base == null || !Files.isDirectory(base)) {
            return;
        }
        // 尽力而为：SQLite 的 -wal/-shm 可能还没被释放，删不掉就留给系统临时目录清理
        try (Stream<Path> walk = Files.walk(base)) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 文件仍被占用，忽略
                }
            }
        }
    }

    @Test
    @DisplayName("GET /api/health 返回 ok 与版本号")
    void returnsOkWithVersion() throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/health"))
                        .timeout(Duration.ofSeconds(10))
                        .GET()
                        .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("content-type").orElse(""))
                .contains("application/json");
        assertThat(response.body()).contains("\"status\":\"ok\"").contains("\"name\":\"a1ex\"");
    }
}
