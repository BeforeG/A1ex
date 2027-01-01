package io.a1ex.tools;

import io.a1ex.common.event.AgentStreamEvent.ApprovalRequired;
import io.a1ex.common.model.*;
import io.a1ex.common.util.*;
import io.a1ex.storage.repo.ToolApprovalRepository;
import java.time.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public final class ApprovalGate {
    public record ApprovalDecision(boolean approved, boolean rememberForSession, String note) {}
    private final ToolApprovalRepository repo;
    private final Duration timeout;
    private final ConcurrentMap<String, CompletableFuture<ApprovalDecision>> waiting = new ConcurrentHashMap<>();

    public ApprovalGate(ToolApprovalRepository repo, Duration timeout) {
        this.repo = repo;
        this.timeout = timeout;
        repo.pending().forEach(r -> repo.resolve(r.id(), ApprovalStatus.CANCELLED, "Server restarted", Instant.now()));
    }

    public ApprovalDecision await(String runId, String conversationId, String callId, ToolRegistry.View tool, String arguments,
                                  Consumer<ApprovalRequired> notify) {
        String id = Ids.next();
        String summary = SecretMasker.redact(tool.description());
        var future = new CompletableFuture<ApprovalDecision>();
        waiting.put(id, future);
        try {
            repo.save(new ToolApprovalRequest(id, runId, conversationId, callId, tool.name(), summary, arguments, tool.riskLevel(),
                    ApprovalStatus.PENDING, null, Instant.now(), null));
            notify.accept(new ApprovalRequired(runId, id, callId, tool.name(), summary, arguments, tool.riskLevel()));
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            if (repo.resolve(id, ApprovalStatus.EXPIRED, null, Instant.now())) {
                return new ApprovalDecision(false, false, "Expired");
            }
            return future.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        } catch (ExecutionException e) {
            throw new IllegalStateException("Approval unavailable");
        } finally {
            waiting.remove(id);
            if (!future.isDone()) repo.resolve(id, ApprovalStatus.CANCELLED, null, Instant.now());
        }
    }

    public boolean resolve(String id, ApprovalDecision decision) {
        var future = waiting.get(id);
        if (future == null) return false;
        var status = decision.approved() ? ApprovalStatus.APPROVED : ApprovalStatus.DENIED;
        return repo.resolve(id, status, SecretMasker.redact(decision.note()), Instant.now()) && future.complete(decision);
    }
}
