package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class PersonaRepository {
    private final SqliteDatabase db;
    private final Jdbc jdbc;
    private final JdbcTable<Persona> rows;

    public PersonaRepository(SqliteDatabase db) {
        this.db = db;
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "personas",
                "id, name, tagline, avatar_key, soul_markdown, agent_markdown, temperature, built_in, " +
                "is_default",
                PersonaRepository::read, v -> new Object[]{
                    v.id(), v.name(), v.tagline(), v.avatarKey(), v.soulMarkdown(), v.agentMarkdown(),
                    v.temperature(), v.builtIn(), v.isDefault()
                });
    }

    private static Persona read(ResultSet r) throws SQLException {
        return new Persona(
                r.getString("id"), r.getString("name"), r.getString("tagline"), r.getString("avatar_key"),
                r.getString("soul_markdown"), r.getString("agent_markdown"), r.getDouble("temperature"),
                r.getBoolean("built_in"), r.getBoolean("is_default"));
    }

    public void save(Persona value) {
        db.transaction(() -> {
            if (value.isDefault()) jdbc.update("UPDATE personas SET is_default = 0 WHERE is_default = 1");
            rows.save(value);
            return null;
        });
    }

    public Optional<Persona> find(String id) {
        return rows.find(id);
    }

    public List<Persona> list() {
        return rows.list("ORDER BY rowid");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    public Optional<Persona> findDefault() {
        return rows.list("WHERE is_default = 1").stream().findFirst();
    }

    public void seed(Persona value) {
        rows.insertIfAbsent(value);
    }
}
