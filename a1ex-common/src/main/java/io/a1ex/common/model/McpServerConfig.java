package io.a1ex.common.model;

import java.util.List;
import java.util.Map;

public record McpServerConfig(
        String id,
        String name,
        McpTransport transport,
        String command,
        List<String> args,
        Map<String, String> env,
        String url,
        boolean enabled) {
    public McpServerConfig {
        args = args == null ? List.of() : List.copyOf(args);
        env = env == null ? Map.of() : Map.copyOf(env);
    }
}
