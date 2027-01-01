package io.a1ex.storage.repo;

import com.fasterxml.jackson.core.type.TypeReference;
import io.a1ex.common.model.*;
import io.a1ex.common.util.JsonCodec;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class McpServerRepository {
    private final Jdbc jdbc;
    private final JdbcTable<McpServerConfig> rows;

    public McpServerRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "mcp_servers",
                "id, name, transport, command, args, env, url, enabled",
                McpServerRepository::read, v -> new Object[]{
                    v.id(), v.name(), v.transport(), v.command(), v.args(), v.env(), v.url(), v.enabled()
                });
    }

    private static McpServerConfig read(ResultSet r) throws SQLException {
        return new McpServerConfig(
                r.getString("id"), r.getString("name"), McpTransport.valueOf(r.getString("transport")),
                r.getString("command"), JsonCodec.read(r.getString("args"), new TypeReference<>() {}),
                JsonCodec.read(r.getString("env"), new TypeReference<>() {}), r.getString("url"),
                r.getBoolean("enabled"));
    }

    public void save(McpServerConfig value) {
        rows.save(value);
    }

    public Optional<McpServerConfig> find(String id) {
        return rows.find(id);
    }

    public List<McpServerConfig> list() {
        return rows.list("ORDER BY rowid");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    public record Discovery(String status, String toolsJson) {}

    public void synced(String id, String status, String toolsJson) {
        jdbc.update("UPDATE mcp_servers SET sync_status=?, discovered_tools=? WHERE id=?", status, toolsJson, id);
    }

    public Discovery discovery(String id) {
        return jdbc.query("SELECT sync_status, discovered_tools FROM mcp_servers WHERE id=?",
                r -> new Discovery(r.getString(1), r.getString(2)), id).getFirst();
    }
}
