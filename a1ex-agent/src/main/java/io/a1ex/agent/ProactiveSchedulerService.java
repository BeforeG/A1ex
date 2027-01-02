package io.a1ex.agent;

import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.common.util.Ids;
import io.a1ex.storage.SqliteDatabase;
import io.a1ex.storage.repo.*;
import org.springframework.scheduling.support.CronExpression;
import org.slf4j.LoggerFactory;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;

public final class ProactiveSchedulerService implements AutoCloseable {
    public record Input(String name, String description, ScheduleType scheduleType, String cronExpression, Instant runAt,
                        String prompt, String providerId, String modelId, String workspaceId, Boolean deliverBriefing,
                        Boolean enabled) {}

    private final SqliteDatabase db;
    private final ScheduledTaskRepository tasks;
    private final AlarmRepository alarms;
    private final BriefingRepository briefings;
    private final NotificationBus bus;
    private final BriefingComposer composer;
    private final Clock clock;
    private final Duration interval;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(
            Thread.ofVirtual().name("a1ex-scheduler").factory());
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final Set<String> active = ConcurrentHashMap.newKeySet();

    public ProactiveSchedulerService(SqliteDatabase db, NotificationBus bus, BriefingComposer composer,
                                     Clock clock, Duration interval) {
        this.db = db;
        this.tasks = new ScheduledTaskRepository(db);
        this.alarms = new AlarmRepository(db);
        this.briefings = new BriefingRepository(db);
        this.bus = bus;
        this.composer = composer;
        this.clock = clock;
        this.interval = interval;
    }

    public void start() {
        if (interval.isZero()) return;
        timer.scheduleWithFixedDelay(() -> {
            try {
                poll(true);
            } catch (RuntimeException failure) {
                LoggerFactory.getLogger(getClass()).warn("Scheduler poll failed: {}", failure.getClass().getSimpleName());
            }
        }, interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    public String zoneId() { return clock.getZone().getId(); }

    private static String normalizeCron(String value) {
        if (value == null) throw new ValidationException("Missing cron expression");
        String[] fields = value.strip().split("\\s+");
        if (fields.length != 5 && fields.length != 6) throw new ValidationException("Expected five or six cron fields");
        return (fields.length == 5 ? "0 " : "") + String.join(" ", fields);
    }

    private Instant nextCron(String expression, Instant now) {
        try {
            var next = CronExpression.parse(expression).next(now.atZone(clock.getZone()));
            if (next != null) return next.toInstant();
        } catch (IllegalArgumentException ignored) {
            // Keep the validation error independent of the parser implementation.
        }
        throw new ValidationException("Expected a valid five- or six-field cron expression");
    }

    public ScheduledTask find(String id) {
        return tasks.find(id).orElseThrow(() -> new ResourceNotFoundException("Schedule not found"));
    }

    public List<ScheduledTask> list() { return tasks.list(); }

    private static <T> T or(T input, T previous) { return input == null ? previous : input; }

    public synchronized ScheduledTask save(String id, Input input) {
        var old = id == null ? new ScheduledTask(Ids.next(), "", null, null, null, null, "", null, null,
                null, true, true, null, null, null) : find(id);
        if (active.contains(old.id())) throw new A1exException(ErrorCode.CONFLICT, "Task running");
        var type = or(input.scheduleType(), old.scheduleType());
        String cron = type == ScheduleType.CRON ? normalizeCron(or(input.cronExpression(), old.cronExpression())) : null;
        Instant once = type == ScheduleType.ONCE ? or(input.runAt(), old.runAt()) : null;
        String name = or(input.name(), old.name());
        String prompt = or(input.prompt(), old.prompt());
        if (name.isBlank() || prompt.isBlank() || type == null || cron == null && once == null) {
            throw new ValidationException("Missing schedule details");
        }
        boolean enabled = or(input.enabled(), old.enabled());
        Instant next = type == ScheduleType.CRON ? nextCron(cron, clock.instant()) : once;
        var task = new ScheduledTask(old.id(), name, or(input.description(), old.description()), type, cron, once,
                prompt, or(input.providerId(), old.providerId()), or(input.modelId(), old.modelId()),
                or(input.workspaceId(), old.workspaceId()), or(input.deliverBriefing(), old.deliverBriefing()),
                enabled, enabled ? next : null, old.lastRunAt(), old.lastRunStatus());
        tasks.save(task);
        return task;
    }

    public synchronized void delete(String id) {
        if (active.contains(id)) throw new A1exException(ErrorCode.CONFLICT, "Task running");
        if (!tasks.delete(id)) throw new ResourceNotFoundException("Schedule not found");
    }

    public void tick() { poll(false); }

    private void poll(boolean async) {
        Instant now = clock.instant();
        for (var alarm : alarms.due(now)) {
            Instant next = alarm.triggerAt();
            int days = switch (Objects.toString(alarm.repeatRule(), "")) {
                case "DAILY" -> 1;
                case "WEEKLY" -> 7;
                default -> 0;
            };
            if (days > 0) {
                var zone = clock.getZone();
                var scheduled = next.atZone(zone);
                long missed = ChronoUnit.DAYS.between(scheduled.toLocalDate(), now.atZone(zone).toLocalDate());
                next = scheduled.plusDays(Math.max(1, missed / days) * days).toInstant();
                if (!next.isAfter(now)) next = next.atZone(zone).plusDays(days).toInstant();
            }
            var updated = new Alarm(alarm.id(), alarm.title(), next, alarm.repeatRule(), alarm.note(), alarm.soundKey(),
                    days == 0 ? "TRIGGERED" : "ACTIVE", alarm.createdAt());
            if (alarms.advance(alarm, updated)) bus.publish("alarm", alarm);
        }
        for (var task : tasks.due(now)) {
            if (!claim(task)) continue;
            if (async) workers.submit(() -> execute(task, true));
            else execute(task, true);
        }
    }

    private synchronized boolean claim(ScheduledTask task) {
        return tasks.find(task.id()).filter(task::equals).isPresent() && active.add(task.id());
    }

    public Briefing runNow(String id) {
        var task = find(id);
        if (!claim(task)) throw new A1exException(ErrorCode.CONFLICT, "Task running");
        return execute(task, false);
    }

    private ScheduledTask after(ScheduledTask t, Instant now, boolean scheduled, String status) {
        boolean consume = scheduled || t.nextRunAt() != null && !t.nextRunAt().isAfter(now);
        boolean enabled = t.enabled() && !(consume && t.scheduleType() == ScheduleType.ONCE);
        Instant next = !enabled ? null : consume ? nextCron(t.cronExpression(), now) : t.nextRunAt();
        return new ScheduledTask(t.id(), t.name(), t.description(), t.scheduleType(), t.cronExpression(), t.runAt(),
                t.prompt(), t.providerId(), t.modelId(), t.workspaceId(), t.deliverBriefing(), enabled, next, now, status);
    }

    private Briefing execute(ScheduledTask task, boolean scheduled) {
        try {
            var composition = composer.compose(task, LocalDate.now(clock), clock.getZone());
            var now = clock.instant();
            var card = new Briefing(Ids.next(), task.id(), task.name(), "MUSE", composition.text(), true, false, now);
            db.transaction(() -> {
                tasks.save(after(task, now, scheduled, composition.fallback() ? "LOCAL_FALLBACK" : "SUCCESS"));
                if (task.deliverBriefing() || !scheduled) briefings.save(card);
                return null;
            });
            if (task.deliverBriefing() || !scheduled) bus.publish("briefing", card);
            return card;
        } catch (RuntimeException error) {
            tasks.save(after(task, clock.instant(), scheduled, "FAILED"));
            throw error;
        } finally {
            active.remove(task.id());
        }
    }

    @Override public void close() {
        timer.shutdownNow();
        workers.shutdownNow();
        timer.close();
        workers.close();
    }
}
