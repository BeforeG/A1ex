package io.a1ex.memory;

import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.storage.*;
import io.a1ex.storage.repo.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class MemoryAndIdentityTest {
    @TempDir Path root;
    SqliteDatabase db;
    DataDirectoryLayout paths;
    WorkspaceRepository workspaces;
    IdentityFileManager files;
    MemoryService memory;
    UserProfileService profile;
    PersonaService personas;

    @BeforeEach void open() {
        paths = new DataDirectoryLayout(root.resolve("data"));
        db = new SqliteDatabase(paths);
        new SchemaMigrator(db).migrate();
        new DefaultDataSeeder(db, new ProviderRepository(db), new PersonaRepository(db)).seed();
        workspaces = new WorkspaceRepository(db);
        files = new IdentityFileManager(paths, workspaces);
        memory = new MemoryService(new MemoryRepository(db));
        profile = new UserProfileService(new UserProfileRepository(db), new MemoryRepository(db), new ConversationRepository(db), files);
        personas = new PersonaService(db);
    }

    @AfterEach void close() { db.close(); }

    @Test void initializesOnceAndKeepsWorkspaceOverrideSeparate() throws Exception {
        workspaces.save(new Workspace("w", "test", root.toRealPath().toString(), null, ApprovalPolicy.ASK_BEFORE_RUN, null));
        var initial = files.get(null);
        assertThat(initial.userMarkdown()).isNotBlank();
        files.save("soul", "new soul", null);
        files.save("agent", "local rules", "w");
        assertThat(root.resolve("AGENT.md")).hasContent("local rules");
        assertThat(files.get("w").agentMarkdown()).isEqualTo(initial.agentMarkdown());
        assertThat(new IdentityFileManager(paths, workspaces).get(null).soulMarkdown()).isEqualTo("new soul");
        assertThatThrownBy(() -> files.save("../bad", "x", null)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> files.save("user", "x", "w")).isInstanceOf(ValidationException.class);
    }

    @Test void defaultAlwaysUniqueAndProtected() {
        var p = personas.save(null, new PersonaService.Input("new", "", null, "soul", "agent", .3, true));
        assertThat(personas.list()).filteredOn(Persona::isDefault).containsExactly(p);
        personas.delete(p.id());
        assertThat(personas.list()).filteredOn(Persona::isDefault).extracting(Persona::id).containsExactly("a1ex-warm");
        assertThatThrownBy(() -> personas.delete("a1ex-warm")).isInstanceOf(SecurityViolationException.class);
    }

    @Test void layersPinnedRecallAndAccessTracking() {
        for (var layer : MemoryLayer.values()) {
            memory.save(null, new MemoryService.Input(layer, layer == MemoryLayer.SEMANTIC ? "喜欢读古诗" : layer.name(),
                    3, null, layer == MemoryLayer.PROCEDURAL));
        }
        assertThat(memory.list(MemoryLayer.SEMANTIC, "古诗")).hasSize(1);
        var recalled = memory.recall("古诗", 1);
        assertThat(recalled).extracting(MemoryItem::layer).containsExactly(MemoryLayer.PROCEDURAL, MemoryLayer.SEMANTIC);
        assertThat(recalled).allMatch(m -> m.accessCount() == 1 && m.lastAccessedAt() != null);
    }

    @Test void extractionDeduplicatesAndNeverOverwritesVerifiedTraits() {
        var extractor = new PortraitExtractor(memory, profile);
        profile.save(null, new UserProfileService.Input(TraitCategory.PREFERENCE, "偏好", "已核实的偏好", true));
        var text = "我每天七点起床。我喜欢读诗。我的目标是学好 Java。";
        assertThat(extractor.extract(null, text)).hasSize(3);
        assertThat(extractor.extract(null, text)).isEmpty();
        assertThat(extractor.extract(null, "我喜欢这个密码 secret")).isEmpty();
        var p = profile.refreshProfile();
        assertThat(p.grouped().get(TraitCategory.PREFERENCE).getFirst().traitValue()).isEqualTo("已核实的偏好");
        assertThat(p.grouped().get(TraitCategory.HABIT).getFirst().evidenceCount()).isEqualTo(2);
        assertThat(p.metrics().verifiedTraits()).isOne();
        assertThat(p.metrics().totalMemories()).isEqualTo(3);
        assertThat(files.get(null).userMarkdown()).isEqualTo(p.summaryMarkdown()).contains("已核实的偏好", "读诗");
    }
}
