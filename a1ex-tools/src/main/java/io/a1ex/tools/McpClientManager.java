package io.a1ex.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.core.type.TypeReference;
import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.common.util.*;
import io.a1ex.storage.SecretVault;
import io.a1ex.storage.repo.McpServerRepository;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

public final class McpClientManager {
    private final McpServerRepository repo;
    private final ToolRegistry registry;
    private final SecretVault vault;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

    public McpClientManager(McpServerRepository repo, ToolRegistry registry, SecretVault vault) {
        this.repo = repo;
        this.registry = registry;
        this.vault = vault;
        for (var server : repo.list()) {
            if (server.enabled()) register(server, JsonCodec.read(repo.discovery(server.id()).toolsJson(), JsonNode.class));
        }
    }

    public synchronized McpServerConfig create(McpServerConfig server) {
        if (!server.name().matches("[A-Za-z0-9_-]{1,24}") || repo.list().stream().anyMatch(s -> s.name().equals(server.name()))) {
            throw new ValidationException("Expected a unique MCP server name");
        }
        if (server.transport() == McpTransport.STDIO) {
            if (server.command() == null || server.command().isBlank()) throw new ValidationException("Missing executable");
        } else {
            try {
                var uri = URI.create(server.url());
                if (!Set.of("http", "https").contains(uri.getScheme()) || uri.getHost() == null
                        || uri.getUserInfo() != null || uri.getRawQuery() != null) throw new IllegalArgumentException();
            } catch (RuntimeException e) {
                throw new ValidationException("Invalid MCP URL");
            }
        }
        var env = new HashMap<String, String>();
        server.env().forEach((k, v) -> env.put(k, SecretMasker.mask(v)));
        var masked = new McpServerConfig(server.id(), server.name(), server.transport(), server.command(),
                server.args(), env, server.url(), server.enabled());
        if (!env.isEmpty()) vault.put("mcp/" + server.id(), JsonCodec.write(server.env()));
        repo.save(masked);
        return masked;
    }

    public synchronized void delete(String id) {
        var server = find(id);
        remove(server);
        repo.delete(id);
        vault.remove("mcp/" + id);
    }

    private McpServerConfig find(String id) {
        return repo.find(id).orElseThrow(() -> new ResourceNotFoundException("MCP server not found"));
    }

    private void remove(McpServerConfig server) {
        for (var item : JsonCodec.read(repo.discovery(server.id()).toolsJson(), JsonNode.class)) {
            registry.remove(toolName(server, item));
        }
    }

    private String toolName(McpServerConfig server, JsonNode item) {
        return "mcp_" + server.name() + "_" + item.path("name").asText().replaceAll("[^A-Za-z0-9_-]", "_");
    }

    public synchronized void sync(String id) {
        var server = find(id);
        if (!server.enabled()) throw new ValidationException("MCP server disabled");
        try {
            var tools = invoke(server, "tools/list", Map.of()).path("tools");
            if (!tools.isArray()) throw new ExternalServiceException("Invalid MCP catalog");
            var names = new HashSet<String>();
            for (var item : tools) {
                String name = toolName(server, item);
                if (item.path("name").asText().isBlank() || !names.add(name) || name.length() > 64) {
                    throw new ValidationException("Invalid MCP tool name");
                }
            }
            var previous = new HashSet<String>();
            for (var item : JsonCodec.read(repo.discovery(id).toolsJson(), JsonNode.class)) {
                previous.add(toolName(server, item));
            }
            if (registry.list().stream().anyMatch(t -> names.contains(t.name()) && !previous.contains(t.name()))) {
                throw new ValidationException("MCP namespace collision");
            }
            for (String old : previous) {
                if (names.contains(old)) registry.detach(old);
                else registry.remove(old);
            }
            register(server, tools);
            repo.synced(id, "READY", tools.toString());
        } catch (RuntimeException e) {
            repo.synced(id, "ERROR", repo.discovery(id).toolsJson());
            throw e;
        }
    }

    private void register(McpServerConfig server, JsonNode catalog) {
        for (JsonNode item : catalog) {
            registry.register(new A1exTool() {
                public String name() { return toolName(server, item); }
                public String category() { return "mcp"; }
                public String description() { return item.path("description").asText(name()); }
                public ToolRiskLevel riskLevel() { return ToolRiskLevel.EXTERNAL; }
                public Map<String, Object> parametersSchema() {
                    return item.path("inputSchema").isObject()
                            ? JsonCodec.read(item.get("inputSchema").toString(), new TypeReference<>() {}) : Map.of();
                }
                public String execute(ToolContext context, Map<String, Object> args) {
                    var result = invoke(server, "tools/call", Map.of("name", item.get("name").asText(), "arguments", args));
                    if (result.path("isError").asBoolean()) throw new ExternalServiceException("MCP tool failed");
                    return result.path("content").toString();
                }
            });
        }
    }

    private JsonNode invoke(McpServerConfig server, String method, Map<String, Object> params) {
        try (var session = new Session(server)) {
            var job = new FutureTask<>(() -> {
                session.open();
                session.send(1, "initialize", Map.of("protocolVersion", "2025-03-26", "capabilities", Map.of(),
                        "clientInfo", Map.of("name", "A1ex", "version", "1.0.0")));
                session.send(0, "notifications/initialized", Map.of());
                return session.send(2, method, params);
            });
            Thread.startVirtualThread(job);
            try {
                return job.get(25, TimeUnit.SECONDS);
            } finally {
                job.cancel(true);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        } catch (Exception e) {
            throw new ExternalServiceException("MCP request failed");
        }
    }

    private final class Session implements AutoCloseable {
        private final McpServerConfig server;
        private volatile Process process;
        private volatile InputStream events;
        private BufferedReader input;
        private URI endpoint;
        private String sessionId;

        Session(McpServerConfig server) {
            this.server = server;
        }

        void open() throws Exception {
            if (server.transport() == McpTransport.STDIO) {
                var command = new ArrayList<>(server.args());
                command.addFirst(server.command());
                var builder = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD);
                builder.environment().keySet().removeIf(k -> k.matches("(?i).*(KEY|TOKEN|SECRET|PASS|CREDENTIAL).*"));
                vault.get("mcp/" + server.id()).ifPresent(json ->
                        builder.environment().putAll(JsonCodec.read(json, new TypeReference<Map<String, String>>() {})));
                process = builder.start();
                input = process.inputReader(StandardCharsets.UTF_8);
            } else {
                endpoint = URI.create(server.url());
            }
        }

        JsonNode send(int id, String method, Map<String, Object> params) throws Exception {
            var rpc = new LinkedHashMap<String, Object>();
            rpc.put("jsonrpc", "2.0");
            if (id > 0) rpc.put("id", id);
            rpc.put("method", method);
            rpc.put("params", params);
            String body = JsonCodec.write(rpc);
            if (process != null) {
                var out = process.outputWriter(StandardCharsets.UTF_8);
                out.write(body + "\n");
                out.flush();
                return id == 0 ? null : response(input, id);
            }
            var reply = post(body);
            if (id == 1 && Set.of(404, 405, 406, 415).contains(reply.statusCode())) {
                reply.body().close();
                openLegacyStream();
                reply = post(body);
            }
            try (var stream = reply.body()) {
                if (reply.statusCode() / 100 != 2) throw new IOException();
                sessionId = reply.headers().firstValue("Mcp-Session-Id").orElse(sessionId);
                if (id == 0) return null;
                if (events != null) return response(input, id);
                if (reply.headers().firstValue("Content-Type").orElse("").contains("text/event-stream")) {
                    return response(new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)), id);
                }
                return result(JsonCodec.read(new String(stream.readNBytes(2097152), StandardCharsets.UTF_8), JsonNode.class), id);
            }
        }

        HttpResponse<InputStream> post(String body) throws Exception {
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json").header("Accept", "application/json, text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofString(body));
            if (sessionId != null) request.header("Mcp-Session-Id", sessionId);
            return http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
        }

        void openLegacyStream() throws Exception {
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(10))
                    .header("Accept", "text/event-stream").build();
            var reply = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            events = reply.body();
            if (reply.statusCode() != 200) throw new IOException();
            input = new BufferedReader(new InputStreamReader(events, StandardCharsets.UTF_8));
            for (String line; (line = input.readLine()) != null;) {
                if (!line.startsWith("data:")) continue;
                URI next = endpoint.resolve(line.substring(5).strip());
                if (!endpoint.getAuthority().equals(next.getAuthority()) || !endpoint.getScheme().equals(next.getScheme())) {
                    throw new IOException();
                }
                endpoint = next;
                return;
            }
            throw new EOFException();
        }

        JsonNode response(BufferedReader reader, int id) throws IOException {
            for (String line; (line = reader.readLine()) != null;) {
                if (line.startsWith("data:")) line = line.substring(5).strip();
                if (!line.startsWith("{")) continue;
                var node = JsonCodec.read(line, JsonNode.class);
                if (node.path("id").asInt() == id) return result(node, id);
            }
            throw new EOFException();
        }

        JsonNode result(JsonNode node, int id) throws IOException {
            if (node.path("id").asInt() != id || !node.has("result") || node.has("error")) throw new IOException();
            return node.get("result");
        }

        public void close() throws IOException {
            if (process != null) ProcessRunner.terminate(process);
            if (events != null) events.close();
        }
    }
}
