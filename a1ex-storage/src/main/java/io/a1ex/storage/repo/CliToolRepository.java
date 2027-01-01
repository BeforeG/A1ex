package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class CliToolRepository {
    private final Jdbc jdbc;
    private final JdbcTable<CliToolConfig> rows;

    public CliToolRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "cli_tools",
                "id, name, description, command_template, risk_level, timeout_seconds, enabled",
                CliToolRepository::read, v -> new Object[]{
                    v.id(), v.name(), v.description(), v.commandTemplate(), v.riskLevel(), v.timeoutSeconds(),
                    v.enabled()
                });
    }

    private static CliToolConfig read(ResultSet r) throws SQLException {
        return new CliToolConfig(
                r.getString("id"), r.getString("name"), r.getString("description"),
                r.getString("command_template"), ToolRiskLevel.valueOf(r.getString("risk_level")),
                r.getInt("timeout_seconds"), r.getBoolean("enabled"));
    }

    public void save(CliToolConfig value) {
        rows.save(value);
    }

    public Optional<CliToolConfig> find(String id) {
        return rows.find(id);
    }

    public List<CliToolConfig> list() {
        return rows.list("ORDER BY rowid");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }
}
