package io.a1ex.storage;

import io.a1ex.storage.repo.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.Instant;

abstract class DatabaseTest {
    static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    @TempDir Path root;
    SqliteDatabase db;
    ProviderRepository providers;
    PersonaRepository personas;
    DefaultDataSeeder seeder;

    @BeforeEach
    void open() {
        db = new SqliteDatabase(new DataDirectoryLayout(root));
        new SchemaMigrator(db).migrate();
        providers = new ProviderRepository(db);
        personas = new PersonaRepository(db);
        seeder = new DefaultDataSeeder(db, providers, personas);
        seeder.seed();
    }

    @AfterEach
    void close() {
        db.close();
    }
}
