package io.a1ex.tools;

import com.fasterxml.jackson.annotation.*;
import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.common.util.Ids;
import io.a1ex.storage.SqliteDatabase;
import io.a1ex.storage.repo.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

public final class LifeSecretaryService {
    public record AlarmInput(String title, Instant triggerAt, String repeatRule, String note, String soundKey,
                             String status, Integer snoozeMinutes, Boolean enabled) {}
    public record Step(String id, String planId, String title, @JsonAlias("completed") boolean done, LocalDate dueDate,
                       Integer priority, Integer sortOrder, String parentId) {}
    public record PlanInput(String title, String category, String description, LocalDate targetDate, Integer priority,
                            List<Step> items) {}
    public record PlanView(@JsonUnwrapped Plan plan, int progress, List<Step> items) {}
    public record WatchInput(String productName, String category, BigDecimal targetPrice, String currency, String notes) {}
    public record Quote(String sourceName, BigDecimal price, String url, Boolean inStock) {}
    public record WatchView(@JsonUnwrapped PriceWatch watch, BigDecimal lowestPrice, BigDecimal latestPrice,
                            boolean targetReached, List<PriceSnapshot> snapshots) {}
    public record DraftInput(String toAddress, String subject, String bodyMarkdown) {}
    public record DraftView(@JsonUnwrapped EmailDraft draft, String status, String errorMessage) {}

    private final SqliteDatabase db;
    private final AlarmRepository alarms;
    private final PlanRepository plans;
    private final PriceWatchRepository watches;
    private final EmailRepository email;

    public LifeSecretaryService(SqliteDatabase db) {
        this.db = db;
        alarms = new AlarmRepository(db);
        plans = new PlanRepository(db);
        watches = new PriceWatchRepository(db);
        email = new EmailRepository(db);
    }

    private static String required(String value) {
        if (value == null || value.isBlank()) throw new ValidationException("Missing required text");
        return value.strip();
    }

    private static <T> T choose(T value, T fallback) { return value == null ? fallback : value; }
    private static ResourceNotFoundException missing() { return new ResourceNotFoundException("Item not found"); }

    public List<Alarm> alarms() { return alarms.list(); }

    public Alarm alarm(String id, AlarmInput input) {
        var old = id == null ? new Alarm(Ids.next(), "", null, null, null, "bell", "ACTIVE")
                : alarms.find(id).orElseThrow(LifeSecretaryService::missing);
        Instant time = choose(input.triggerAt(), old.triggerAt());
        String status = choose(input.status(), old.status());
        if (input.enabled() != null) status = input.enabled() ? "ACTIVE" : "DISMISSED";
        if (input.snoozeMinutes() != null) {
            if (input.snoozeMinutes() < 1) throw new ValidationException("Invalid snooze duration");
            time = Instant.now().plusSeconds(input.snoozeMinutes() * 60L);
            status = "SNOOZED";
        }
        String repeat = choose(input.repeatRule(), old.repeatRule());
        if (time == null || repeat != null && !Set.of("", "NONE", "DAILY", "WEEKLY", "ONCE").contains(repeat)
                || !Set.of("ACTIVE", "SNOOZED", "DISMISSED", "TRIGGERED", "DISABLED").contains(status)) {
            throw new ValidationException("Invalid alarm time, status or repeat rule");
        }
        var result = new Alarm(old.id(), required(choose(input.title(), old.title())), time, repeat,
                choose(input.note(), old.note()), choose(input.soundKey(), old.soundKey()), status, old.createdAt());
        alarms.save(result);
        return result;
    }

    public void deleteAlarm(String id) { if (!alarms.delete(id)) throw missing(); }

    private PlanView view(Plan p) {
        var steps = new ArrayList<Step>();
        for (var step : plans.items(p.id())) {
            steps.add(new Step(step.id(), p.id(), step.title(), step.completed(), step.dueDate(), step.priority(),
                    steps.size(), step.parentId()));
        }
        return new PlanView(p, p.completionPercentage(), steps);
    }

    public List<PlanView> plans() { return plans.list().stream().map(this::view).toList(); }

    public PlanView plan(String id, PlanInput input) {
        return db.transaction(() -> {
            var old = id == null ? new Plan(Ids.next(), "", "个人", null, null, 2, 0) :
                    plans.find(id).orElseThrow(LifeSecretaryService::missing);
            var items = input.items() == null ? view(old).items() : input.items();
            int progress = items.isEmpty() ? 0 : Math.round(100f * items.stream().filter(Step::done).count() / items.size());
            var plan = new Plan(old.id(), required(choose(input.title(), old.title())), choose(input.category(), old.category()),
                    choose(input.description(), old.description()), choose(input.targetDate(), old.targetDate()),
                    choose(input.priority(), old.priority()), progress, old.createdAt());
            plans.save(plan);
            if (input.items() != null) {
                plans.items(plan.id()).forEach(i -> plans.deleteItem(i.id()));
                var seen = new HashSet<String>();
                for (var item : items.stream().sorted(Comparator.comparingInt(s -> choose(s.sortOrder(), Integer.MAX_VALUE))).toList()) {
                    String key = choose(item.id(), Ids.next());
                    if (plans.findItem(key).isPresent() || item.parentId() != null && !seen.contains(item.parentId())
                            || !seen.add(key)) throw new ValidationException("Invalid plan item reference");
                    plans.saveItem(new PlanItem(key, plan.id(), item.parentId(), required(item.title()),
                            item.dueDate(), choose(item.priority(), 2), item.done()));
                }
            }
            return view(plan);
        });
    }

    public PlanView changeStep(String id, String itemId, String title, boolean done) {
        var p = view(plans.find(id).orElseThrow(LifeSecretaryService::missing));
        var steps = new ArrayList<>(p.items());
        if (itemId == null) steps.add(new Step(null, id, title, done, null, null, null, null));
        else {
            var old = steps.stream().filter(s -> s.id().equals(itemId)).findFirst().orElseThrow(LifeSecretaryService::missing);
            steps.set(steps.indexOf(old), new Step(old.id(), id, old.title(), done, old.dueDate(), old.priority(),
                    old.sortOrder(), old.parentId()));
        }
        return plan(id, new PlanInput(null, null, null, null, null, steps));
    }

    public void deletePlan(String id) { if (!plans.delete(id)) throw missing(); }

    public WatchView watch(String id) {
        var watch = watches.find(id).orElseThrow(LifeSecretaryService::missing);
        var history = watches.history(id);
        var lowest = history.stream().filter(PriceSnapshot::inStock).map(PriceSnapshot::price).min(BigDecimal::compareTo).orElse(null);
        return new WatchView(watch, lowest, history.isEmpty() ? null : history.getFirst().price(),
                lowest != null && lowest.compareTo(watch.targetPrice()) <= 0, history);
    }

    public List<WatchView> prices() { return watches.list().stream().map(w -> watch(w.id())).toList(); }

    private static BigDecimal amount(BigDecimal value) {
        if (value == null || value.signum() < 0 || value.precision() > 18 || Math.abs((long) value.scale()) > 8) {
            throw new ValidationException("Invalid price");
        }
        return value;
    }

    public WatchView track(WatchInput input) {
        String id = Ids.next();
        watches.save(new PriceWatch(id, required(input.productName()), choose(input.category(), "其他"),
                amount(input.targetPrice()), choose(input.currency(), "CNY"), input.notes()));
        return watch(id);
    }

    public PriceSnapshot quote(String id, Quote input) {
        if (watches.find(id).isEmpty()) throw missing();
        var result = new PriceSnapshot(Ids.next(), id, required(input.sourceName()), amount(input.price()),
                input.url(), !Boolean.FALSE.equals(input.inStock()), Instant.now());
        watches.saveSnapshot(result);
        return result;
    }

    public void deleteWatch(String id) { if (!watches.delete(id)) throw missing(); }

    public DraftView draft(DraftInput input) {
        var address = required(input.toAddress());
        var subject = required(input.subject());
        if (!address.matches("[^\\s@,;]+@[^\\s@,;]+") || subject.contains("\n") || subject.contains("\r")) {
            throw new ValidationException("Invalid email headers");
        }
        var draft = new EmailDraft(Ids.next(), null, address, subject, required(input.bodyMarkdown()),
                ApprovalStatus.PENDING, Instant.now(), null);
        email.saveDraft(draft);
        return view(draft);
    }

    private DraftView view(EmailDraft draft) {
        var delivery = email.delivery(draft.id());
        return new DraftView(draft, delivery.status(), delivery.errorMessage());
    }

    public List<DraftView> drafts() { return email.listDrafts().stream().map(this::view).toList(); }
}
