package io.a1ex.agent;

import io.a1ex.common.error.ValidationException;
import io.a1ex.common.model.*;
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
        assertThat(events).containsExactly("briefing");
        assertThat(new BriefingRepository(db).inbox(true).getFirst().contentMarkdown()).contains("读书", "整理待办", "2026-02-03");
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
        assertThat(failed.compose(task, LocalDate.of(2026, 2, 3))).contains("整理待办").doesNotContain("private-key");
    }
}
