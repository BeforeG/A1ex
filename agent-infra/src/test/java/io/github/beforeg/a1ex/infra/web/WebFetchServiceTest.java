package io.github.beforeg.a1ex.infra.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.beforeg.a1ex.core.tool.ToolException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 抓取逻辑：正文、重定向、大小与超时限制、重定向到内网被拦截。 */
@DisplayName("网页抓取")
class WebFetchServiceTest {

    private HttpServer server;
    private String base;
    private WebFetchService fetcher;

    /** 测试用策略：本机服务器放行，真实策略的拦截在 PublicWebAddressPolicyTest 里测。 */
    private static final WebAddressPolicy ALLOW_ALL = uri -> uri;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/html",
                exchange -> {
                    String html =
                            "<html><head><title>测试页</title><script>alert('x')</script>"
                                    + "</head><body><p>Hello&nbsp;World</p></body></html>";
                    respond(exchange, 200, "text/html; charset=UTF-8", html);
                });
        server.createContext(
                "/text",
                exchange -> respond(exchange, 200, "text/plain; charset=UTF-8", "line1\nline2"));
        server.createContext(
                "/gbk",
                exchange ->
                        respond(
                                exchange,
                                200,
                                "text/plain; charset=GBK",
                                "你好".getBytes(Charset.forName("GBK"))));
        server.createContext(
                "/image", exchange -> respond(exchange, 200, "image/png", new byte[] {1, 2, 3}));
        server.createContext(
                "/big",
                exchange -> {
                    exchange.getResponseHeaders().add("Content-Type", "text/plain");
                    exchange.sendResponseHeaders(200, 0);
                    try (OutputStream body = exchange.getResponseBody()) {
                        body.write("a".repeat(600 * 1024).getBytes(StandardCharsets.UTF_8));
                    } catch (IOException ignored) {
                        // 客户端提前断开是预期行为
                    }
                });
        server.createContext(
                "/long-text",
                exchange ->
                        respond(exchange, 200, "text/plain; charset=UTF-8", "b".repeat(25_000)));
        server.createContext(
                "/start",
                exchange -> {
                    exchange.getResponseHeaders().add("Location", "/text");
                    exchange.sendResponseHeaders(302, -1);
                    exchange.close();
                });
        server.createContext(
                "/redirect-private",
                exchange -> {
                    exchange.getResponseHeaders().add("Location", "http://10.0.0.1/secret");
                    exchange.sendResponseHeaders(302, -1);
                    exchange.close();
                });
        server.createContext(
                "/loop",
                exchange -> {
                    exchange.getResponseHeaders().add("Location", "/loop");
                    exchange.sendResponseHeaders(302, -1);
                    exchange.close();
                });
        server.createContext(
                "/missing", exchange -> respond(exchange, 404, "text/plain", "not found"));
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        fetcher = new WebFetchService(ALLOW_ALL, HttpClient.newBuilder().build());
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    @DisplayName("抓取 HTML：标题与正文，脚本被丢掉")
    void fetchesHtml() {
        String result = fetcher.fetch(base + "/html");

        assertThat(result).contains("网址：").contains("标题：测试页").contains("Hello World");
        assertThat(result).doesNotContain("alert");
    }

    @Test
    @DisplayName("抓取纯文本")
    void fetchesPlainText() {
        assertThat(fetcher.fetch(base + "/text")).contains("line1\nline2");
    }

    @Test
    @DisplayName("按响应头里的编码解码")
    void decodesDeclaredCharset() {
        assertThat(fetcher.fetch(base + "/gbk")).contains("你好");
    }

    @Test
    @DisplayName("非文本类型被拒绝")
    void rejectsBinaryContentType() {
        assertThatThrownBy(() -> fetcher.fetch(base + "/image"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("不是文本内容");
    }

    @Test
    @DisplayName("响应超过 512 KB 被拒绝")
    void rejectsOversizeResponse() {
        assertThatThrownBy(() -> fetcher.fetch(base + "/big"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("网页太大");
    }

    @Test
    @DisplayName("正文超过 20000 字符时截断")
    void truncatesLongText() {
        assertThat(fetcher.fetch(base + "/long-text")).contains("只显示前 20000 个字符");
    }

    @Test
    @DisplayName("跟随重定向")
    void followsRedirect() {
        String result = fetcher.fetch(base + "/start");

        assertThat(result).contains("line1").contains("网址：").contains("/text");
    }

    @Test
    @DisplayName("重定向到内网地址被拦截")
    void blocksRedirectToPrivateAddress() {
        WebAddressPolicy blockingPolicy =
                uri -> {
                    if (uri.getHost() != null && uri.getHost().equals("10.0.0.1")) {
                        throw new ToolException("不能访问本机或内网地址：" + uri.getHost());
                    }
                    return uri;
                };
        WebFetchService guarded =
                new WebFetchService(blockingPolicy, HttpClient.newBuilder().build());

        assertThatThrownBy(() -> guarded.fetch(base + "/redirect-private"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("内网");
    }

    @Test
    @DisplayName("重定向次数超限即停")
    void rejectsRedirectLoop() {
        assertThatThrownBy(() -> fetcher.fetch(base + "/loop"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("重定向次数太多");
    }

    @Test
    @DisplayName("HTTP 错误码给出可读错误")
    void rejectsHttpError() {
        assertThatThrownBy(() -> fetcher.fetch(base + "/missing"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("HTTP 404");
    }

    @Test
    @DisplayName("真实策略下本机地址在发请求前就被拦截")
    void blocksLoopbackWithStandardPolicy() {
        assertThatThrownBy(() -> WebFetchService.standard().fetch(base + "/html"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("本机或内网");
    }

    @Test
    @DisplayName("空地址与错误格式")
    void rejectsInvalidUrl() {
        assertThatThrownBy(() -> fetcher.fetch("  "))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("不能为空");
        assertThatThrownBy(() -> fetcher.fetch("ht tp://x"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("格式不正确");
    }

    private static void respond(
            HttpExchange exchange, int status, String contentType, String body) {
        respond(exchange, status, contentType, body.getBytes(StandardCharsets.UTF_8));
    }

    private static void respond(
            HttpExchange exchange, int status, String contentType, byte[] body) {
        try {
            exchange.getResponseHeaders().add("Content-Type", contentType);
            exchange.sendResponseHeaders(status, body.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(body);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } finally {
            exchange.close();
        }
    }

    @SuppressWarnings("unused")
    private static URI uri(String value) {
        return URI.create(value);
    }
}
