package io.a1ex.storage;

import io.a1ex.common.error.A1exException;
import io.a1ex.common.model.*;
import io.a1ex.storage.repo.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.*;

class RagAndLifeRepositoriesTest extends DatabaseTest {
    @Test
    void ftsTracksEditsAndCascadeDeletesAndRejectsDuplicateDocuments() {
        var rag = new RagRepository(db);
        rag.saveCollection(new RagCollection("c", "Knowledge", null, null, NOW));
        var document = new RagDocument("d", "c", "file.md", null, "hash", NOW);
        rag.saveDocument(document);
        assertThat(rag.byHash("c", "hash")).contains(document);
        assertThatThrownBy(() -> rag.saveDocument(new RagDocument("dup", "c", "copy", null, "hash", NOW)))
                .isInstanceOf(A1exException.class);
        rag.saveChunk(new RagChunk("a", "d", 0, "SQLite storage", 1, null, new float[]{1f, .25f}));
        var match = rag.search("c", "sqlite", 3).getFirst();
        assertThat(match.chunk().embedding()).containsExactly(1f, .25f);
        assertThat(match.ftsScore()).isPositive();
        assertThat(rag.search("other", "sqlite", 3)).isEmpty();
        rag.saveChunk(new RagChunk("a", "d", 0, "知识库", null, null, null));
        assertThat(rag.search("c", "sqlite", 3)).isEmpty();
        assertThat(rag.search("c", "知识库", 3)).hasSize(1);
        rag.deleteCollection("c");
        assertThat(rag.listChunks()).isEmpty();
        assertThat(rag.listDocuments()).isEmpty();
        assertThat(rag.search("c", "知识库", 3)).isEmpty();
    }

    @Test
    void dueTasksAndInboxUseTimeAndUnreadFlags() {
        var tasks = new ScheduledTaskRepository(db);
        var briefings = new BriefingRepository(db);
        var alarms = new AlarmRepository(db);
        var task = new ScheduledTask("t", "morning", null, ScheduleType.ONCE, null, NOW,
                "daily", null, null, null, true, true, NOW, null, null);
        tasks.save(task);
        assertThat(tasks.due(NOW.minusNanos(1))).isEmpty();
        assertThat(tasks.due(NOW)).containsExactly(task);
        var card = new Briefing("b", "t", "daily", "news", "ok", true, false, NOW);
        briefings.save(card);
        briefings.save(new Briefing("read", null, "old", "news", "ok", false, true, NOW));
        assertThat(briefings.inbox(true)).containsExactly(card);
        tasks.delete("t");
        assertThat(briefings.find("b").orElseThrow().taskId()).isNull();
        var alarm = new Alarm("a", "wake", NOW, null, null, "bell", "ACTIVE");
        alarms.save(alarm);
        assertThat(alarms.due(NOW)).containsExactly(alarm);
        alarms.delete("a");
        assertThat(alarms.list()).isEmpty();
    }

    @Test
    void plansPreserveHierarchyAndCascade() {
        var plans = new PlanRepository(db);
        var day = LocalDate.of(2026, 1, 1);
        var plan = new Plan("p", "goal", "study", "", day, 1, 0);
        plans.save(plan);
        var first = new PlanItem("i", "p", null, "read", day, 1, false);
        var second = new PlanItem("j", "p", "i", "notes", null, 2, false);
        plans.saveItem(first);
        plans.saveItem(second);
        assertThat(plans.find("p")).contains(plan);
        assertThat(plans.items("p")).containsExactly(first, second);
        plans.delete("p");
        assertThat(plans.listItems()).isEmpty();
    }

    @Test
    void lowestPriceExcludesOutOfStockQuotes() {
        var prices = new PriceWatchRepository(db);
        var watch = new PriceWatch("w", "book", "study", new BigDecimal("10.25"), "CNY", null);
        prices.save(watch);
        assertThat(prices.find("w")).contains(watch);
        var quote = new PriceSnapshot("s", "w", "store", new BigDecimal("12.75"), null, true, NOW);
        prices.saveSnapshot(quote);
        prices.saveSnapshot(new PriceSnapshot("x", "w", "sold", BigDecimal.ONE, null, false, NOW));
        assertThat(prices.lowest("w")).contains(quote);
        prices.delete("w");
        assertThat(prices.history("w")).isEmpty();
    }

    @Test
    void emailApprovalIsExplicitAndSingleUse() {
        var mail = new EmailRepository(db);
        var config = new EmailConfig("c", "smtp.example.org", 587, "user", "me@example.org", true);
        var draft = new EmailDraft("d", "c", "you@example.org", "hi", "hello", ApprovalStatus.PENDING, NOW, null);
        mail.saveConfig(config);
        mail.saveDraft(draft);
        assertThat(mail.findConfig("c")).contains(config);
        assertThat(mail.findDraft("d")).contains(draft);
        assertThat(mail.approve("d")).isTrue();
        assertThat(mail.approve("d")).isFalse();
        assertThat(mail.findDraft("d").orElseThrow().approvalStatus()).isEqualTo(ApprovalStatus.APPROVED);
    }
}
