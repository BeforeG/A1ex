package io.a1ex.server.service;

import io.a1ex.agent.AgentHarnessService;
import io.a1ex.agent.NotificationBus;
import io.a1ex.common.error.A1exException;
import io.a1ex.common.error.ErrorCode;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Admission and shutdown share a lock so no stream can register after the drain starts. */
@Component
public final class SseStreams {
    private final NotificationBus bus;
    private final AgentHarnessService agent;
    private final Map<SseEmitter, Runnable> subscriptions = new ConcurrentHashMap<>();
    private final Set<SseEmitter> turns = ConcurrentHashMap.newKeySet();
    private boolean stopping;

    public SseStreams(NotificationBus bus, AgentHarnessService agent) {
        this.bus = bus;
        this.agent = agent;
    }

    private void checkOpen() {
        if (stopping) throw new A1exException(ErrorCode.SERVICE_UNAVAILABLE, "Server shutting down");
    }

    public synchronized SseEmitter notifications() throws IOException {
        checkOpen();
        var emitter = new SseEmitter(1_800_000L);
        emitter.send(SseEmitter.event().comment("connected"));
        var unsubscribe = bus.subscribe((event, data) -> {
            try {
                emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        });
        subscriptions.put(emitter, unsubscribe);
        Runnable remove = () -> unsubscribe(emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(error -> remove.run());
        return emitter;
    }

    private void unsubscribe(SseEmitter emitter) {
        var remove = subscriptions.remove(emitter);
        if (remove != null) remove.run();
    }

    public synchronized void registerTurn(SseEmitter emitter) {
        checkOpen();
        turns.add(emitter);
        emitter.onCompletion(() -> turns.remove(emitter));
    }

    // ContextClosedEvent precedes Tomcat's graceful wait for outstanding async requests.
    @EventListener(ContextClosedEvent.class)
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public void shutdown() {
        synchronized (this) {
            if (stopping) return;
            stopping = true;
        }
        for (var emitter : subscriptions.keySet()) {
            unsubscribe(emitter);
            emitter.complete();
        }
        try {
            agent.close();
        } finally {
            // A blocked model must not hold a servlet request open past the run grace period.
            turns.forEach(SseEmitter::complete);
            turns.clear();
        }
    }
}
