package io.a1ex.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class SchemaMigrator {
    private static final List<String> MIGRATIONS = List.of(
            "V1__core_tables.sql", "V2__rag_memory_identity.sql", "V3__scheduler_mcp_life.sql",
            "V4__tool_registry.sql", "V5__knowledge_and_life.sql", "V6__snapshots_and_approvals.sql",
            "V7__conversation_controls.sql");
    private final SqliteDatabase db;

    public SchemaMigrator(SqliteDatabase db) {
        this.db = db;
    }

    public void migrate() {
        db.transaction(() -> db.withConnection(connection -> {
            try (var statement = connection.createStatement()) {
                int version;
                try (var result = statement.executeQuery("PRAGMA user_version")) {
                    if (!result.next()) throw new IllegalStateException("Missing SQLite schema version");
                    version = result.getInt(1);
                }
                if (version > MIGRATIONS.size()) throw new IllegalStateException("Newer A1ex database detected");
                while (version < MIGRATIONS.size()) {
                    // Blank lines delimit statements so trigger bodies can contain semicolons.
                    for (String sql : load(MIGRATIONS.get(version)).split("\\R[ \\t]*\\R")) {
                        if (!sql.isBlank()) statement.execute(sql);
                    }
                    statement.execute("PRAGMA user_version = " + ++version);
                }
                // Run on every startup, including databases already at V7.
                statement.executeUpdate("UPDATE conversations SET approval_policy='ASK_BEFORE_RUN' WHERE approval_policy='FULL_AUTO'");
            }
            return null;
        }));
    }

    private String load(String name) {
        try (var input = getClass().getResourceAsStream("/db/migration/" + name)) {
            if (input == null) throw new IllegalStateException("Missing migration " + name);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read migration " + name, e);
        }
    }
}
