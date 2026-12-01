package io.github.beforeg.a1ex.infra.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("模型连接测试")
class ModelConnectionTesterTest {

    private HttpServer server;

    private String startServer(int status, String body) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/models",
                exchange -> {
                    byte[] payload = body.getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(status, payload.length);
                    exchange.getResponseBody().write(payload);
                    exchange.close();
                });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    @Test
    @DisplayName("200 表示连接成功")
    void okOn200() throws IOException {
        String baseUrl = startServer(200, "{\"data\":[]}");

        var result = new ModelConnectionTester().test(baseUrl, "sk-test");

        assertThat(result.status()).isEqualTo(ConnectionStatus.OK);
        assertThat(result.httpStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("401 与 403 归为 Key 无效")
    void invalidKeyOn401And403() throws IOException {
        String unauthorized = startServer(401, "{\"error\":\"invalid key\"}");
        assertThat(new ModelConnectionTester().test(unauthorized, "sk-test").status())
                .isEqualTo(ConnectionStatus.INVALID_KEY);
        stopServer();

        String forbidden = startServer(403, "{}");
        assertThat(new ModelConnectionTester().test(forbidden, "sk-test").status())
                .isEqualTo(ConnectionStatus.INVALID_KEY);
    }

    @Test
    @DisplayName("5xx 归为服务端错误，并带上状态码")
    void serverErrorOn500() throws IOException {
        String baseUrl = startServer(500, "boom");

        var result = new ModelConnectionTester().test(baseUrl, "sk-test");

        assertThat(result.status()).isEqualTo(ConnectionStatus.SERVER);
        assertThat(result.httpStatus()).isEqualTo(500);
        assertThat(result.message()).contains("500");
    }

    @Test
    @DisplayName("端口没开时归为网络错误")
    void networkErrorWhenUnreachable() throws IOException {
        // 先起一个服务拿到端口，再关掉，保证这个端口上没人监听
        HttpServer probe = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        probe.start();
        int port = probe.getAddress().getPort();
        probe.stop(0);

        var result = new ModelConnectionTester().test("http://127.0.0.1:" + port, "sk-test");

        assertThat(result.status()).isEqualTo(ConnectionStatus.NETWORK);
        assertThat(result.httpStatus()).isNull();
    }

    @Test
    @DisplayName("没填 Key 时直接说没填，不发请求")
    void missingKey() {
        var result = new ModelConnectionTester().test("https://api.deepseek.com", "  ");

        assertThat(result.status()).isEqualTo(ConnectionStatus.MISSING_KEY);
    }

    @Test
    @DisplayName("地址非法归为网络错误并说明原因")
    void invalidUrl() {
        var result = new ModelConnectionTester().test("not a url", "sk-test");

        assertThat(result.status()).isEqualTo(ConnectionStatus.NETWORK);
        assertThat(result.message()).contains("不是合法 URL");
    }

    @Test
    @DisplayName("地址结尾多余的斜杠会被去掉")
    void stripsTrailingSlash() throws IOException {
        String baseUrl = startServer(200, "{}");

        var result = new ModelConnectionTester().test(baseUrl + "///", "sk-test");

        assertThat(result.status()).isEqualTo(ConnectionStatus.OK);
    }
}
