package io.a1ex.agent;

import io.a1ex.common.error.ValidationException;
import io.a1ex.common.model.*;
import io.a1ex.common.util.JsonCodec;
import com.fasterxml.jackson.databind.JsonNode;
import dev.langchain4j.data.message.AiMessage;
import io.a1ex.tools.ToolContext;
import io.a1ex.llm.*;
import io.a1ex.memory.*;
import io.a1ex.rag.*;
import io.a1ex.storage.*;
import io.a1ex.storage.repo.*;
import io.a1ex.tools.LifeSecretaryService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class ProactiveSchedulerServiceTest {
    @TempDir Path root;
    final Instant now = Instant.parse("2026-02-03T08:00:00Z");
    final NotificationBus bus = new NotificationBus();
    final List<String> events = new ArrayList<>();
    SqliteDatabase db;
    ProactiveSchedulerService scheduler;
    BriefingComposer composer;
    AlarmRepository alarms;
    LifeSecretaryService life;

    @BeforeEach void setup() {
        var paths = new DataDirectoryLayout(root);
        db = new SqliteDatabase(paths);
        new SchemaMigrator(db).migrate();
        var providers = new ProviderRepository(db);
        new DefaultDataSeeder(db, providers, new PersonaRepository(db)).seed();
        life = new LifeSecretaryService(db);
        alarms = new AlarmRepository(db);
        var files = new IdentityFileManager(paths, new WorkspaceRepository(db));
        var profile = new UserProfileService(new UserProfileRepository(db), new MemoryRepository(db),
                new ConversationRepository(db), files);
        var rag = new HybridRagService(db, new HashedLexicalVectorProvider());
        var credentials = new ProviderCredentials(new SecretVault(paths), providers);
        composer = new BriefingComposer(life, profile, rag, providers, credentials,
                (r, t, h) -> { throw new AssertionError("No outbound requests"); }, new ModelProfileRegistry());
        bus.subscribe((name, value) -> events.add(name));
        scheduler = at(now);
    }

    ProactiveSchedulerService at(Instant instant) {
        return new ProactiveSchedulerService(db, bus, composer, Clock.fixed(instant, ZoneOffset.UTC), Duration.ZERO);
    }

    ProactiveSchedulerService.Input input(ScheduleType type, String cron, Instant runAt) {
        return new ProactiveSchedulerService.Input("早报", null, type, cron, runAt, "整理待办",
                null, null, null, true, true);
    }

    @AfterEach void close() {
        scheduler.close();
        db.close();
    }

    @Test void onceProducesLocalBriefingOnlyOnce() {
        life.plan(null, new LifeSecretaryService.PlanInput("读书", null, null, null, null, null));
        scheduler.save(null, input(ScheduleType.ONCE, null, now));
        scheduler.tick();
        scheduler.tick();
        assertThat(scheduler.list().getFirst().enabled()).isFalse();
        assertThat(scheduler.list().getFirst().lastStatus()).isEqualTo("LOCAL_FALLBACK");
        assertThat(events).containsExactly("briefing");
        assertThat(new BriefingRepository(db).inbox(true).getFirst().contentMarkdown()).contains("读书", "整理待办", "2026-02-03");
    }

    @Test void briefingUsesSchedulerZoneAndMinutePrecisionForAlarms() {
        var trigger = Instant.parse("2027-01-10T12:00:47Z");
        alarms.save(new Alarm("demo", "答辩", trigger, "NONE", null, null, "ACTIVE"));
        var task = scheduler.save(null, input(ScheduleType.ONCE, null, trigger));
        assertThat(scheduler.runNow(task.id()).contentMarkdown()).contains("答辩 · 2027-01-10 12:00\n");
        var shanghai = Clock.fixed(now, ZoneId.of("Asia/Shanghai"));
        try (var local = new ProactiveSchedulerService(db, bus, composer, shanghai, Duration.ZERO)) {
            assertThat(local.runNow(task.id()).contentMarkdown()).contains("答辩 · 2027-01-10 20:00\n");
        }
    }

    @Test void cronAdvancesAndManualRunPreservesFutureTrigger() {
        var task = scheduler.save(null, input(ScheduleType.CRON, "0 0 9 * * *", null));
        assertThat(task.nextRunAt()).isEqualTo(now.plusSeconds(3600));
        assertThat(scheduler.runNow(task.id()).unread()).isTrue();
        assertThat(scheduler.list().getFirst().nextRunAt()).isEqualTo(task.nextRunAt());
        try (var later = at(task.nextRunAt())) {
            later.tick();
            assertThat(later.list().getFirst().nextRunAt()).isEqualTo(task.nextRunAt().plusSeconds(86400));
        }
        assertThat(events).containsExactly("briefing", "briefing");
        assertThatThrownBy(() -> scheduler.save(null, input(ScheduleType.CRON, "bad", null)))
                .isInstanceOf(ValidationException.class);
    }

    @Test void schedulingToolCoversAllActionsAndBothCronFormats() {
        var tool = new ScheduleTool(scheduler);
        var context = new ToolContext("chat", "run", null);
        var created = JsonCodec.read(tool.execute(context, Map.of("action", "create", "name", "Daily",
                "prompt", "Plan", "cronExpression", "  0   9 * * * ")), JsonNode.class);
        assertThat(created.get("zoneId").asText()).isEqualTo("Z");
        assertThat(created.get("nextRunAt").asText()).isEqualTo("2026-02-03T09:00:00Z");
        assertThat(created.at("/task/cronExpression").asText()).isEqualTo("0 0 9 * * *");
        String id = created.get("taskId").asText();
        tool.execute(context, Map.of("action", "update", "taskId", id, "cronExpression", "0 30 10 * * *"));
        assertThat(scheduler.find(id).nextRunAt()).isEqualTo(now.plusSeconds(9000));
        tool.execute(context, Map.of("action", "toggle", "taskId", id, "enabled", false));
        assertThat(scheduler.find(id).enabled()).isFalse();
        assertThat(tool.execute(context, Map.of("action", "list"))).contains("Daily", "zoneId");
        assertThat(tool.execute(context, Map.of("action", "run_now", "taskId", id))).contains("LOCAL_FALLBACK", "briefing");
        assertThatThrownBy(() -> tool.execute(context, Map.of("action", "toggle", "taskId", id)))
                .isInstanceOf(ValidationException.class);
        tool.execute(context, Map.of("action", "delete", "taskId", id));
        assertThat(scheduler.list()).isEmpty();
        tool.execute(context, Map.of("action", "create", "name", "Once", "prompt", "test",
                "scheduleType", "ONCE", "runAt", "2026-02-04T10:00:00+08:00"));
        assertThat(scheduler.list().getFirst().nextRunAt()).isEqualTo(Instant.parse("2026-02-04T02:00:00Z"));
    }

    @Test void localNoneCanGenerateWithoutAnyCredentials() {
        var providers = new ProviderRepository(db);
        var paths = new DataDirectoryLayout(root);
        var files = new IdentityFileManager(paths, new WorkspaceRepository(db));
        var profile = new UserProfileService(new UserProfileRepository(db), new MemoryRepository(db),
                new ConversationRepository(db), files);
        var credentials = new ProviderCredentials(new SecretVault(paths), providers);
        var local = new BriefingComposer(life, profile, new HybridRagService(db, new HashedLexicalVectorProvider()),
                providers, credentials, (r, t, h) -> new LlmClient.Result(AiMessage.from("local model"), 4, 2),
                new ModelProfileRegistry());
        try (var service = new ProactiveSchedulerService(db, bus, local, Clock.fixed(now, ZoneOffset.UTC), Duration.ZERO)) {
            var task = service.save(null, new ProactiveSchedulerService.Input("test", null, ScheduleType.CRON,
                    "0 10 * * *", null, "prompt", "ollama", null, null, true, true));
            assertThat(service.runNow(task.id()).contentMarkdown()).isEqualTo("local model");
            assertThat(service.find(task.id()).lastStatus()).isEqualTo("SUCCESS");
        }
    }

    @Test void dueAlarmsAdvanceWithoutRepeatedEvents() {
        for (String repeat : List.of("NONE", "DAILY", "WEEKLY")) {
            alarms.save(new Alarm(repeat, repeat, now, repeat, null, null, "ACTIVE"));
        }
        scheduler.tick();
        scheduler.tick();
        assertThat(events).containsExactly("alarm", "alarm", "alarm");
        assertThat(alarms.find("NONE").orElseThrow().status()).isEqualTo("TRIGGERED");
        assertThat(alarms.find("DAILY").orElseThrow().triggerAt()).isEqualTo(now.plusSeconds(86400));
        assertThat(alarms.find("WEEKLY").orElseThrow().triggerAt()).isEqualTo(now.plusSeconds(7 * 86400));
    }

    @Test void disconnectAndFailedSubscriberAreIsolated() {
        var received = new ArrayList<String>();
        bus.subscribe((name, value) -> { throw new IllegalStateException(); });
        var remove = bus.subscribe((name, value) -> received.add(name));
        bus.publish("approval", "review");
        remove.run();
        bus.publish("alarm", "hello");
        assertThat(received).containsExactly("approval");
        assertThat(events).containsExactly("approval", "alarm");
    }

    @Test void unreachableConfiguredModelFallsBackWithoutLeakingItsError() {
        var providers = new ProviderRepository(db);
        var paths = new DataDirectoryLayout(root);
        var credentials = new ProviderCredentials(new SecretVault(paths), providers);
        credentials.save(providers.findDefault().orElseThrow(), new ProviderCredentials.Secrets("private-key", Map.of()));
        var files = new IdentityFileManager(paths, new WorkspaceRepository(db));
        var profile = new UserProfileService(new UserProfileRepository(db), new MemoryRepository(db),
                new ConversationRepository(db), files);
        var failed = new BriefingComposer(life, profile, new HybridRagService(db, new HashedLexicalVectorProvider()),
                providers, credentials, (r, t, h) -> { throw new IllegalStateException("private-key"); }, new ModelProfileRegistry());
        var task = scheduler.save(null, input(ScheduleType.ONCE, null, now.plusSeconds(3600)));
        assertThat(failed.compose(task, LocalDate.of(2026, 2, 3)).text()).contains("整理待办").doesNotContain("private-key");
    }
}
