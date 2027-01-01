package io.a1ex.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.common.util.JsonCodec;
import io.a1ex.storage.*;
import io.a1ex.storage.repo.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

public class McpClientAndCliToolTest {
    @TempDir Path root;
    ToolRegistry registry;
    SqliteDatabase db;
    McpServerRepository servers;
    McpClientManager manager;
    String java = ProcessHandle.current().info().command().orElseThrow();

    @BeforeEach void open() {
        var paths = new DataDirectoryLayout(root);
        db = new SqliteDatabase(paths);
        new SchemaMigrator(db).migrate();
        registry = new ToolRegistry(new ToolSettingsRepository(db));
        servers = new McpServerRepository(db);
        manager = new McpClientManager(servers, registry, new SecretVault(paths));
    }

    @AfterEach void close() { db.close(); }

    private static String reply(String body) {
        var request = JsonCodec.read(body, JsonNode.class);
        if (!request.has("id")) return "";
        Object result = switch (request.path("method").asText()) {
            case "initialize" -> Map.of("protocolVersion", "2025-03-26");
            case "tools/list" -> Map.of("tools", List.of(Map.of("name", "echo", "description", "echo",
                    "inputSchema", Map.of("type", "object"))));
            case "tools/call" -> Map.of("content", List.of(Map.of("type", "text", "text", "hello")));
            default -> throw new IllegalArgumentException();
        };
        return JsonCodec.write(Map.of("jsonrpc", "2.0", "id", request.path("id").asInt(), "result", result));
    }

    public static void main(String[] args) throws Exception {
        var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        for (String line; (line = input.readLine()) != null;) {
            String answer = reply(line);
            if (!answer.isEmpty()) System.out.println(answer);
        }
    }

    @Test void realStdioProcessInitializesDiscoversAndCalls() throws Exception {
        var args = List.of("-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                getClass().getName());
        var server = manager.create(new McpServerConfig("s", "local", McpTransport.STDIO, java, args,
                Map.of("API_KEY", "sk-private-key"), null, true));
        assertThat(server.env().get("API_KEY")).doesNotContain("private");
        verifyMcp();
    }

    @Test void streamableHttpAcceptsSseFramesAndSessionId() throws Exception {
        var http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        http.createContext("/mcp", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (body.contains("\"initialize\"")) ex.getResponseHeaders().set("Mcp-Session-Id", "session");
            else if (!"session".equals(ex.getRequestHeaders().getFirst("Mcp-Session-Id"))) {
                ex.sendResponseHeaders(400, -1);
                ex.close();
                return;
            }
            var answer = reply(body);
            if (answer.isEmpty()) ex.sendResponseHeaders(202, -1);
            else {
                byte[] bytes = ("event: message\ndata: " + answer + "\n\n").getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("Content-Type", "text/event-stream");
                ex.sendResponseHeaders(200, bytes.length);
                ex.getResponseBody().write(bytes);
            }
            ex.close();
        });
        http.start();
        try {
            manager.create(new McpServerConfig("s", "local", McpTransport.SSE, null, null, null,
                    "http://127.0.0.1:" + http.getAddress().getPort() + "/mcp", true));
            verifyMcp();
        } finally {
            http.stop(0);
        }
    }

    void verifyMcp() throws Exception {
        manager.sync("s");
        assertThat(servers.discovery("s").status()).isEqualTo("READY");
        assertThat(registry.require("mcp_local_echo").execute(null, Map.of())).contains("hello");
        registry.configure("mcp_local_echo", false, null, null);
        manager.sync("s");
        assertThat(registry.view("mcp_local_echo").enabled()).isFalse();
        manager.delete("s");
        assertThat(registry.list()).isEmpty();
    }

    @Test void cliInterpolatesIndividualArgumentsWithoutShell() throws Exception {
        var cli = new CliToolAdapter(new CliToolConfig("t", "test", "", "\"" + java + "\" -version",
                ToolRiskLevel.COMMAND, 10, true));
        var workspace = new Workspace("w", "demo", root.toString(), "", ApprovalPolicy.DENY, null);
        assertThat(cli.execute(new ToolContext("c", "r", workspace), Map.of())).contains("exit=0");
        var template = new CliToolAdapter(new CliToolConfig("t", "test", "", "echo {{name}}",
                ToolRiskLevel.COMMAND, 10, true));
        assertThat(template.expand(Map.of("name", "a b"))).containsExactly("echo", "a b");
        for (var bad : List.of("foo & echo", "-option", "a;b", "$(id)")) {
            assertThatThrownBy(() -> template.expand(Map.of("name", bad))).isInstanceOf(ValidationException.class);
        }
    }
}
