package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.storage.SqliteDatabase;
import java.util.List;

public final class ToolSettingsRepository {
    public record Setting(String name, boolean enabled, ToolRiskLevel riskLevel, ApprovalPolicy approvalPolicy) {}
    private final Jdbc jdbc;

    public ToolSettingsRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
    }

    public List<Setting> list() {
        return jdbc.query("SELECT * FROM tool_settings", r -> new Setting(r.getString("name"), r.getBoolean("enabled"),
                r.getString("risk_level") == null ? null : ToolRiskLevel.valueOf(r.getString("risk_level")),
                r.getString("approval_policy") == null ? null : ApprovalPolicy.valueOf(r.getString("approval_policy"))));
    }

    public void save(Setting s) {
        jdbc.update("INSERT OR REPLACE INTO tool_settings(name,enabled,risk_level,approval_policy) VALUES(?,?,?,?)",
                s.name(), s.enabled(), s.riskLevel(), s.approvalPolicy());
    }

    public void delete(String name) {
        jdbc.update("DELETE FROM tool_settings WHERE name=?", name);
    }
}
