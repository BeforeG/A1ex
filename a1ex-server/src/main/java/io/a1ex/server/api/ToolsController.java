package io.a1ex.server.api;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.JsonNode;
import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.common.util.*;
import io.a1ex.storage.repo.*;
import io.a1ex.tools.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class ToolsController {
    private final ToolRegistry tools;
    private final McpClientManager manager;
    private final McpServerRepository servers;
    private final CliToolRepository cli;

    public ToolsController(ToolRegistry tools, McpClientManager manager, McpServerRepository servers, CliToolRepository cli) {
        this.tools = tools;
        this.manager = manager;
        this.servers = servers;
        this.cli = cli;
    }

    public record Settings(Boolean enabled, ToolRiskLevel riskLevel, ApprovalPolicy approvalPolicy) {}
    public record Server(@NotBlank String name, @NotNull McpTransport transport, String command, List<String> args,
                         Map<String, String> env, String url, Boolean enabled) {}
    public record ServerView(@JsonUnwrapped McpServerConfig config, String status, JsonNode tools) {}
    public record Cli(@NotBlank String name, String description, @NotBlank String commandTemplate,
                      ToolRiskLevel riskLevel, Integer timeoutSeconds, Boolean enabled) {}

    @GetMapping("/tools")
    Items<ToolRegistry.View> tools() { return new Items<>(tools.list()); }

    @PatchMapping("/tools/{name}")
    ToolRegistry.View configure(@PathVariable String name, @RequestBody Settings body) {
        return tools.configure(name, body.enabled(), body.riskLevel(), body.approvalPolicy());
    }

    private ServerView view(McpServerConfig server) {
        var discovery = servers.discovery(server.id());
        return new ServerView(server, discovery.status(), JsonCodec.read(discovery.toolsJson(), JsonNode.class));
    }

    @GetMapping("/mcp/servers")
    Items<ServerView> servers() {
        return new Items<>(servers.list().stream().map(this::view).toList());
    }

    @PostMapping("/mcp/servers")
    @ResponseStatus(HttpStatus.CREATED)
    ServerView create(@RequestBody @Valid Server body) {
        return view(manager.create(new McpServerConfig(Ids.next(), body.name(), body.transport(), body.command(),
                body.args(), body.env(), body.url(), !Boolean.FALSE.equals(body.enabled()))));
    }

    @PostMapping("/mcp/servers/{id}/sync")
    ServerView sync(@PathVariable String id) {
        manager.sync(id);
        return view(servers.find(id).orElseThrow());
    }

    @DeleteMapping("/mcp/servers/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteServer(@PathVariable String id) { manager.delete(id); }

    @GetMapping("/cli-tools")
    Items<CliToolConfig> cli() {
        return new Items<>(cli.list().stream().map(config -> {
            var effective = tools.view(config.name());
            return new CliToolConfig(config.id(), config.name(), config.description(), config.commandTemplate(),
                    effective.riskLevel(), config.timeoutSeconds(), effective.enabled());
        }).toList());
    }

    @PostMapping("/cli-tools")
    @ResponseStatus(HttpStatus.CREATED)
    synchronized CliToolConfig createCli(@RequestBody @Valid Cli body) {
        if (body.name().startsWith("mcp_")) throw new ValidationException("Reserved MCP namespace");
        var config = new CliToolConfig(Ids.next(), body.name(), body.description(), body.commandTemplate(),
                Objects.requireNonNullElse(body.riskLevel(), ToolRiskLevel.COMMAND),
                Objects.requireNonNullElse(body.timeoutSeconds(), 30), !Boolean.FALSE.equals(body.enabled()));
        tools.register(new CliToolAdapter(config));
        try {
            if (!config.enabled()) tools.configure(config.name(), false, null, null);
            cli.save(config);
        } catch (RuntimeException e) {
            tools.remove(config.name());
            throw e;
        }
        return config;
    }

    @DeleteMapping("/cli-tools/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    synchronized void deleteCli(@PathVariable String id) {
        var config = cli.find(id).orElseThrow(() -> new ResourceNotFoundException("CLI tool not found"));
        tools.remove(config.name());
        cli.delete(id);
    }
}
