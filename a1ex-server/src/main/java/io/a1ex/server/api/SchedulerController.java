package io.a1ex.server.api;

import io.a1ex.agent.*;
import io.a1ex.common.error.ResourceNotFoundException;
import io.a1ex.common.model.*;
import io.a1ex.storage.repo.BriefingRepository;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.io.IOException;
import java.io.UncheckedIOException;

@RestController
@RequestMapping("/api/v1")
public class SchedulerController {
    private final ProactiveSchedulerService scheduler;
    private final BriefingRepository briefings;
    private final NotificationBus notifications;

    public SchedulerController(ProactiveSchedulerService scheduler, BriefingRepository briefings, NotificationBus notifications) {
        this.scheduler = scheduler;
        this.briefings = briefings;
        this.notifications = notifications;
    }

    @GetMapping("/schedules")
    Items<ScheduledTask> list() { return new Items<>(scheduler.list()); }

    @PostMapping("/schedules") @ResponseStatus(HttpStatus.CREATED)
    ScheduledTask create(@RequestBody ProactiveSchedulerService.Input input) { return scheduler.save(null, input); }

    @PutMapping("/schedules/{id}")
    ScheduledTask update(@PathVariable String id, @RequestBody ProactiveSchedulerService.Input input) {
        return scheduler.save(id, input);
    }

    @DeleteMapping("/schedules/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable String id) { scheduler.delete(id); }

    @PostMapping("/schedules/{id}/run-now")
    Briefing run(@PathVariable String id) { return scheduler.runNow(id); }

    @GetMapping("/briefings")
    Items<Briefing> briefings(@RequestParam(defaultValue = "false") boolean unreadOnly) {
        return new Items<>(briefings.inbox(unreadOnly));
    }

    public record Flags(Boolean unread, Boolean pinned) {}

    @PatchMapping("/briefings/{id}")
    Briefing updateBriefing(@PathVariable String id, @RequestBody Flags flags) {
        var old = briefings.find(id).orElseThrow(() -> new ResourceNotFoundException("Briefing not found"));
        var card = new Briefing(id, old.taskId(), old.title(), old.category(), old.contentMarkdown(),
                flags.unread() == null ? old.unread() : flags.unread(), flags.pinned() == null ? old.pinned() : flags.pinned(),
                old.createdAt());
        briefings.save(card);
        return card;
    }

    @DeleteMapping("/briefings/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteBriefing(@PathVariable String id) {
        if (!briefings.delete(id)) throw new ResourceNotFoundException("Briefing not found");
    }

    @GetMapping(value = "/events/notifications", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter events() throws IOException {
        var emitter = new SseEmitter(1800000L);
        var unsubscribe = notifications.subscribe((event, data) -> {
            try {
                emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        });
        emitter.onCompletion(unsubscribe);
        emitter.onTimeout(unsubscribe);
        emitter.onError(error -> unsubscribe.run());
        emitter.send(SseEmitter.event().comment("connected"));
        return emitter;
    }
}
