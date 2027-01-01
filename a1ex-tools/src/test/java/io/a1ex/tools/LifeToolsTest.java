package io.a1ex.tools;

import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.common.util.JsonCodec;
import io.a1ex.storage.*;
import io.a1ex.storage.repo.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class LifeToolsTest {
    @TempDir Path root;
    SqliteDatabase db;
    SecretVault vault;
    LifeSecretaryService life;
    ToolRegistry registry;

    @BeforeEach void open() {
        var paths = new DataDirectoryLayout(root);
        vault = new SecretVault(paths);
        db = new SqliteDatabase(paths);
        new SchemaMigrator(db).migrate();
        life = new LifeSecretaryService(db);
        registry = new ToolRegistry(new ToolSettingsRepository(db));
        LifeTools.register(registry, life);
    }

    @AfterEach void close() { db.close(); }

    JsonNode run(String name, Map<String, Object> args) throws Exception {
        return JsonCodec.read(registry.require(name).execute(null, args), JsonNode.class);
    }

    @Test void allLifeOperationsAreGatedAndPlansRecalculate() throws Exception {
        assertThat(registry.list()).hasSize(4).allMatch(t -> t.riskLevel() == ToolRiskLevel.MUTATING);
        assertThat(registry.specifications()).hasSize(4);
        run("manage_alarm", Map.of("title", "tea", "triggerAt", "2030-01-01T08:00:00Z"));
        assertThat(run("manage_alarm", Map.of("action", "list")).size()).isOne();
        String plan = run("manage_plan", Map.of("title", "learn")).get("id").asText();
        var added = run("manage_plan", Map.of("action", "add_item", "planId", plan, "title", "read"));
        String item = added.at("/items/0/id").asText();
        assertThat(run("manage_plan", Map.of("action", "toggle_item", "planId", plan, "itemId", item))
                .get("progress").asInt()).isEqualTo(100);
    }

    @Test void priceHistoryExcludesUnavailableQuotesFromMinimum() throws Exception {
        var watch = run("track_price", Map.of("productName", "pen", "targetPrice", 15));
        var id = watch.get("id").asText();
        run("track_price", Map.of("action", "snapshot", "watchId", id, "sourceName", "A", "price", 3, "inStock", false));
        var priced = run("track_price", Map.of("action", "snapshot", "watchId", id, "sourceName", "B", "price", 12));
        assertThat(priced.get("lowestPrice").asInt()).isEqualTo(12);
        assertThat(priced.get("targetReached").asBoolean()).isTrue();
    }

    @Test void draftNeedsExplicitApprovalAndCredentialsNeverReachDatabase() throws Exception {
        var calls = new AtomicInteger();
        var service = new EmailDeliveryService(db, vault, (config, password, draft) -> {
            assertThat(password).isEqualTo("smtp-private-password");
            assertThat(draft.approvalStatus()).isEqualTo(ApprovalStatus.APPROVED);
            calls.incrementAndGet();
        });
        var view = service.save(new EmailDeliveryService.Input("mail.example.org", 587, "me", "me@example.org",
                true, "smtp-private-password", true));
        assertThat(view.passwordMasked()).doesNotContain("private");
        var draft = run("draft_email", Map.of("toAddress", "to@example.org", "subject", "mail", "bodyMarkdown", "text"));
        assertThat(draft.get("approvalStatus").asText()).isEqualTo("PENDING");
        assertThat(calls.get()).isZero();
        var id = draft.get("id").asText();
        assertThat(service.sendDraft(id).status()).isEqualTo("SENT");
        assertThatThrownBy(() -> service.sendDraft(id)).isInstanceOf(A1exException.class);
        assertThat(calls.get()).isOne();
        db.checkpoint();
        for (var file : List.of("a1ex.db", "vault.enc")) {
            assertThat(Files.readString(root.resolve(file), StandardCharsets.ISO_8859_1)).doesNotContain("smtp-private-password");
        }
        assertThat(service.save(new EmailDeliveryService.Input("other.example.org", 587, "me", "me@example.org",
                true, null, true)).hasPassword()).isFalse();
    }

    @Test void deliveryFailureIsPersistedWithoutTransportSecrets() {
        var service = new EmailDeliveryService(db, vault, (c, p, d) -> { throw new Exception("private " + p); });
        service.save(new EmailDeliveryService.Input("mail.example.org", 587, "a", "a@example.org", true, "pass", true));
        var draft = life.draft(new LifeSecretaryService.DraftInput("b@example.org", "hi", "text"));
        assertThat(service.sendDraft(draft.draft().id()).status()).isEqualTo("FAILED");
        assertThat(life.drafts().getFirst().errorMessage()).isNotBlank().doesNotContain("private", "pass");
        assertThat(life.drafts().getFirst().draft().sentAt()).isNull();
    }
}
