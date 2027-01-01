package io.a1ex.llm;

import io.a1ex.storage.*;
import io.a1ex.storage.repo.*;
import io.a1ex.common.model.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

abstract class Fixture {
    @TempDir Path root;
    DataDirectoryLayout paths;
    SqliteDatabase db;
    ProviderRepository providers;
    ProviderCredentials credentials;
    ConversationRepository chats;
    MessageRepository messages;
    PersonaRepository personas;
    WorkspaceRepository workspaces;

    @BeforeEach void open() {
        paths = new DataDirectoryLayout(root.resolve("data"));
        db = new SqliteDatabase(paths);
        new SchemaMigrator(db).migrate();
        providers = new ProviderRepository(db);
        credentials = new ProviderCredentials(new SecretVault(paths), providers);
        chats = new ConversationRepository(db);
        messages = new MessageRepository(db);
        personas = new PersonaRepository(db);
        workspaces = new WorkspaceRepository(db);
        new DefaultDataSeeder(db, providers, personas).seed();
    }

    @AfterEach void close() { db.close(); }
}
