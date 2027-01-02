package io.a1ex.tools;

import io.a1ex.common.event.AgentStreamEvent.ApprovalRequired;
import io.a1ex.common.model.*;
import io.a1ex.common.util.*;
import io.a1ex.storage.repo.ToolApprovalRepository;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.*;

public final class ApprovalGate {
    public record ApprovalDecision(boolean approved, boolean rememberForSession, String note) {}
    public record Resolved(String approvalId, String runId, String conversationId, ApprovalStatus status,
                           Instant resolvedAt) {}

    /** One token per run. Registration and cancellation share the gate's state lock. */
    public static final class Run {
        private volatile boolean cancelled;
        public boolean cancelled() { return cancelled; }
        public void check() {
            if (cancelled || Thread.currentThread().isInterrupted()) throw new CancellationException();
        }
    }

    private record Pending(Run run, ToolApprovalRequest request, CompletableFuture<ApprovalDecision> future) {}
    private final ToolApprovalRepository repo;
    private final Duration timeout;
    private final long heartbeatNanos;
    private final BiConsumer<String, Object> publish;
    private final Map<String, Pending> waiting = new HashMap<>();
    private final Queue<Runnable> events = new ConcurrentLinkedQueue<>();
    private final ReentrantLock publisher = new ReentrantLock();

    public ApprovalGate(ToolApprovalRepository repo, Duration timeout) {
        this(repo, timeout, Duration.ofSeconds(10), (event, data) -> {});
    }

    public ApprovalGate(ToolApprovalRepository repo, Duration timeout, Duration heartbeat,
                        BiConsumer<String, Object> publish) {
        this.repo = repo;
        this.timeout = timeout;
        this.heartbeatNanos = heartbeat.toNanos();
        if (heartbeatNanos <= 0) throw new IllegalArgumentException("Heartbeat must be positive");
        this.publish = publish;
        pending();
    }

    public List<ToolApprovalRequest> pending() {
        var result = new ArrayList<ToolApprovalRequest>();
        synchronized (waiting) {
            for (var row : repo.pending()) {
                if (waiting.containsKey(row.id())) result.add(row);
                else finish(row, ApprovalStatus.CANCELLED, null);
            }
        }
        flush();
        return result;
    }

    public ApprovalDecision await(String runId, String conversationId, String callId, ToolRegistry.View tool,
                                  String arguments, Consumer<ApprovalRequired> notify) {
        return await(new Run(), runId, conversationId, callId, tool, arguments, notify, () -> {});
    }

    public ApprovalDecision await(Run run, String runId, String conversationId, String callId, ToolRegistry.View tool,
                                  String arguments, Consumer<ApprovalRequired> notify, Runnable heartbeat) {
        String id = Ids.next();
        String summary = SecretMasker.redact(tool.description());
        var request = new ToolApprovalRequest(id, runId, conversationId, callId, tool.name(), summary, arguments,
                tool.riskLevel(), ApprovalStatus.PENDING, null, Instant.now(), null);
        var event = new ApprovalRequired(runId, id, callId, tool.name(), summary, arguments, tool.riskLevel());
        var future = new CompletableFuture<ApprovalDecision>();
        synchronized (waiting) {
            run.check();
            repo.save(request);
            waiting.put(id, new Pending(run, request, future));
            events.add(() -> publish.accept("approval", event));
        }
        try {
            flush();
            run.check();
            notify.accept(event);
            long start = System.nanoTime();
            while (true) {
                run.check();
                long left = timeout.toNanos() - (System.nanoTime() - start);
                if (left <= 0) {
                    terminate(id, ApprovalStatus.EXPIRED, new ApprovalDecision(false, false, "Expired"));
                    return future.getNow(new ApprovalDecision(false, false, "Expired"));
                }
                try {
                    return future.get(Math.min(left, heartbeatNanos), TimeUnit.NANOSECONDS);
                } catch (TimeoutException e) {
                    if (left > heartbeatNanos && !future.isDone()) heartbeat.run();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        } catch (ExecutionException e) {
            throw new IllegalStateException("Approval unavailable");
        } finally {
            if (!future.isDone()) {
                boolean interrupted = Thread.interrupted();
                try {
                    terminate(id, ApprovalStatus.CANCELLED, null);
                } finally {
                    if (interrupted) Thread.currentThread().interrupt();
                }
            }
        }
    }

    public void cancelRun(String runId, Run run) {
        synchronized (waiting) {
            run.cancelled = true;
            for (var item : List.copyOf(waiting.values())) {
                if (item.run() == run && item.request().runId().equals(runId)) {
                    finish(item.request(), ApprovalStatus.CANCELLED, null);
                }
            }
        }
        flush();
    }

    public boolean resolve(String id, ApprovalDecision decision) {
        return terminate(id, decision.approved() ? ApprovalStatus.APPROVED : ApprovalStatus.DENIED, decision);
    }

    private boolean terminate(String id, ApprovalStatus status, ApprovalDecision decision) {
        boolean updated;
        synchronized (waiting) {
            var item = waiting.get(id);
            updated = item != null && finish(item.request(), status, decision);
        }
        flush();
        return updated;
    }

    // Caller owns waiting. The database's WHERE status='PENDING' is the final arbiter.
    private boolean finish(ToolApprovalRequest row, ApprovalStatus status, ApprovalDecision decision) {
        Instant at = Instant.now();
        var item = waiting.remove(row.id());
        try {
            String note = decision == null ? null : SecretMasker.redact(decision.note());
            if (!repo.resolve(row.id(), status, note, at)) return false;
            var resolved = new Resolved(row.id(), row.runId(), row.conversationId(), status, at);
            events.add(() -> publish.accept("approval_resolved", resolved));
            if (item != null && decision != null) item.future().complete(decision);
            return true;
        } finally {
            if (item != null && !item.future().isDone()) item.future().cancel(false);
        }
    }

    // Publish in commit order. No subscriber ever runs while holding the state lock.
    private void flush() {
        publisher.lock();
        try {
            for (Runnable next; (next = events.poll()) != null;) next.run();
        } finally {
            publisher.unlock();
        }
    }
}
