package io.github.beforeg.a1ex.infra.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import io.github.beforeg.a1ex.core.tool.ToolException;
import io.github.beforeg.a1ex.core.tool.ToolRisk;
import io.github.beforeg.a1ex.infra.web.WebFetchService;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 网页抓取工具作为 A1exTool 的接口。 */
@DisplayName("网页抓取工具")
class WebFetchToolTest {

    private HttpServer server;
    private WebFetchTool tool;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/page",
                exchange -> {
                    byte[] body =
                            "<html><title>标题</title><body>正文内容</body></html>"
                                    .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "text/html; charset=UTF-8");
                    exchange.sendResponseHeaders(200, body.length);
                    try (OutputStream output = exchange.getResponseBody()) {
                        output.write(body);
                    }
                });
        server.start();
        // 测试里放行本机服务器；真实策略在 PublicWebAddressPolicyTest 覆盖
        tool = new WebFetchTool(new WebFetchService(uri -> uri, HttpClient.newBuilder().build()));
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    @DisplayName("名字、风险等级与参数定义")
    void exposesMetadata() {
        assertThat(tool.name()).isEqualTo("fetch_web_page");
        assertThat(tool.risk()).isEqualTo(ToolRisk.READ);
        assertThat(tool.description()).contains("http");

        JsonObjectSchema parameters = (JsonObjectSchema) tool.specification().parameters();
        assertThat(parameters.properties()).containsKey("url");
        assertThat(parameters.required()).containsExactly("url");
    }

    @Test
    @DisplayName("执行抓取并返回正文")
    void fetchesPage() {
        String result =
                tool.execute(
                        Map.of(
                                "url",
                                "http://127.0.0.1:" + server.getAddress().getPort() + "/page"));

        assertThat(result).contains("标题").contains("正文内容");
    }

    @Test
    @DisplayName("缺少 url 时报可读错误")
    void rejectsMissingUrl() {
        assertThatThrownBy(() -> tool.execute(Map.of()))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("缺少参数");
    }
}
