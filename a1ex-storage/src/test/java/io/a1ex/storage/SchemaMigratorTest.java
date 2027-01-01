package io.a1ex.storage;

import io.a1ex.common.model.*;
import io.a1ex.storage.repo.WorkspaceRepository;
import org.junit.jupiter.api.Test;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

class SchemaMigratorTest extends DatabaseTest {
    @Test
    void pragmasApplyToEveryPooledConnection() {
        db.withConnection(first -> db.withConnection(second -> {
            for (var c : new Connection[]{first, second}) {
                assertThat(scalar(c, "PRAGMA foreign_keys")).isEqualTo("1");
                assertThat(scalar(c, "PRAGMA busy_timeout")).isEqualTo("5000");
                assertThat(scalar(c, "PRAGMA synchronous")).isEqualTo("1");
                assertThat(scalar(c, "PRAGMA journal_mode")).isEqualTo("wal");
            }
            return null;
        }));
    }

    @Test
    void migrationsAndSeedingAreRepeatableAndPreserveCustomizations() {
        var config = new ProviderConfig("ollama", "Local", ProviderType.OLLAMA, AuthMode.LOCAL_NONE,
                "http://localhost:11434", "local", Map.of(), 8192, true, true);
        providers.save(config);
        new SchemaMigrator(db).migrate();
        seeder.seed();
        assertThat(providers.list()).hasSize(4);
        assertThat(providers.findDefault()).contains(config);
        assertThat(personas.list()).hasSize(4).allMatch(p -> p.builtIn() && p.agentMarkdown().contains("AGENT"));
        db.withConnection(c -> {
            assertThat(scalar(c, "PRAGMA user_version")).isEqualTo("6");
            assertThat(scalar(c, "PRAGMA integrity_check")).isEqualTo("ok");
            assertThat(scalar(c, "SELECT count(*) FROM sqlite_schema WHERE type='table' AND name='rag_chunks_fts'"))
                    .isEqualTo("1");
            return null;
        });
        db.checkpoint();
        db.close();
        try (var reopened = new SqliteDatabase(new DataDirectoryLayout(root))) {
            assertThat(new io.a1ex.storage.repo.ProviderRepository(reopened).findDefault()).contains(config);
        }
    }

    @Test
    void rollsBackAcrossRepositories() {
        var workspaces = new WorkspaceRepository(db);
        assertThatThrownBy(() -> db.transaction(() -> {
            providers.delete("kimi");
            workspaces.save(new Workspace("w", "Test", "test", null, ApprovalPolicy.DENY, NOW));
            throw new IllegalStateException();
        })).isInstanceOf(IllegalStateException.class);
        assertThat(workspaces.list()).isEmpty();
        assertThat(providers.find("kimi")).isPresent();
    }

    @Test
    void refusesNewerSchema() {
        db.withConnection(c -> {
            try (var statement = c.createStatement()) {
                statement.execute("PRAGMA user_version = 99");
            }
            return null;
        });
        assertThatThrownBy(() -> new SchemaMigrator(db).migrate()).isInstanceOf(IllegalStateException.class);
    }

    private String scalar(Connection c, String sql) throws SQLException {
        try (var statement = c.createStatement(); var row = statement.executeQuery(sql)) {
            assertThat(row.next()).isTrue();
            return row.getString(1);
        }
    }
}
