package io.a1ex.storage.repo;

import com.fasterxml.jackson.core.type.TypeReference;
import io.a1ex.common.model.*;
import io.a1ex.common.util.JsonCodec;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class ProviderRepository {
    private final SqliteDatabase db;
    private final Jdbc jdbc;
    private final JdbcTable<ProviderConfig> rows;

    public ProviderRepository(SqliteDatabase db) {
        this.db = db;
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "provider_configs",
                "id, display_name, provider_type, auth_mode, base_url, default_model, extra_headers, " +
                "context_window_override, enabled, is_default",
                ProviderRepository::read, v -> new Object[]{
                    v.id(), v.displayName(), v.providerType(), v.authMode(), v.baseUrl(), v.defaultModel(),
                    v.extraHeaders(), v.contextWindowOverride(), v.enabled(), v.isDefault()
                });
    }

    private static ProviderConfig read(ResultSet r) throws SQLException {
        return new ProviderConfig(
                r.getString("id"), r.getString("display_name"),
                ProviderType.valueOf(r.getString("provider_type")),
                AuthMode.valueOf(r.getString("auth_mode")), r.getString("base_url"),
                r.getString("default_model"),
                JsonCodec.read(r.getString("extra_headers"), new TypeReference<>() {}),
                (Integer) r.getObject("context_window_override"), r.getBoolean("enabled"),
                r.getBoolean("is_default"));
    }

    public void save(ProviderConfig value) {
        db.transaction(() -> {
            if (value.isDefault()) jdbc.update("UPDATE provider_configs SET is_default = 0 WHERE is_default = 1");
            rows.save(value);
            return null;
        });
    }

    public Optional<ProviderConfig> find(String id) {
        return rows.find(id);
    }

    public Optional<String> credentialRef(String id) {
        return jdbc.query("SELECT credential_ref FROM provider_configs WHERE id = ? AND credential_ref IS NOT NULL",
                row -> row.getString(1), id).stream().findFirst();
    }

    public void saveWithCredentials(ProviderConfig value, String ref) {
        db.transaction(() -> {
            save(value);
            jdbc.update("UPDATE provider_configs SET credential_ref = ? WHERE id = ?", ref, value.id());
            return null;
        });
    }

    public List<ProviderConfig> list() {
        return rows.list("ORDER BY rowid");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    public Optional<ProviderConfig> findDefault() {
        return rows.list("WHERE is_default = 1").stream().findFirst();
    }

    public void seed(ProviderConfig value) {
        rows.insertIfAbsent(value);
    }
}
