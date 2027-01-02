package io.a1ex.tools;

import io.a1ex.common.model.*;
import io.a1ex.storage.*;
import io.a1ex.storage.repo.ToolApprovalRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

class ApprovalGateTest {
    @TempDir Path root;
    SqliteDatabase db;
    ToolApprovalRepository approvals;
    final ToolRegistry.View tool = new ToolRegistry.View("write", "write", "workspace", ToolRiskLevel.MUTATING, null, Map.of(), true);

    @BeforeEach void open() {
        db = new SqliteDatabase(new DataDirectoryLayout(root));
        new SchemaMigrator(db).migrate();
        approvals = new ToolApprovalRepository(db);
    }

    @AfterEach void close() { db.close(); }

    @Test void distinctPendingCallsResumeWithTheirOwnDecisions() throws Exception {
        var gate = new ApprovalGate(approvals, Duration.ofSeconds(5));
        var ids = new ConcurrentHashMap<String, String>();
        var ready = new CountDownLatch(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var one = executor.submit(() -> gate.await("r", "chat", "1", tool, "{}", e -> {
                ids.put(e.callId(), e.approvalId());
                ready.countDown();
            }));
            var two = executor.submit(() -> gate.await("r", "chat", "2", tool, "{}", e -> {
                ids.put(e.callId(), e.approvalId());
                ready.countDown();
            }));
            assertThat(ready.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(approvals.pending()).hasSize(2);
            assertThat(gate.resolve(ids.get("2"), new ApprovalGate.ApprovalDecision(false, false, "no"))).isTrue();
            assertThat(gate.resolve(ids.get("1"), new ApprovalGate.ApprovalDecision(true, true, "yes"))).isTrue();
            assertThat(one.get().approved()).isTrue();
            assertThat(two.get().approved()).isFalse();
            assertThat(gate.resolve(ids.get("1"), new ApprovalGate.ApprovalDecision(false, false, ""))).isFalse();
            assertThat(approvals.pending()).isEmpty();
        }
    }

    @Test void cancellationIsSynchronousAndNoLateDecisionCanWin() throws Exception {
        var events = new CopyOnWriteArrayList<Object>();
        var gate = new ApprovalGate(approvals, Duration.ofSeconds(5), Duration.ofMillis(10), (name, data) -> events.add(data));
        var run = new ApprovalGate.Run();
        var pulse = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var answer = executor.submit(() -> gate.await(run, "r", "chat", "1", tool, "{}", e -> {}, pulse::countDown));
            assertThat(pulse.await(2, TimeUnit.SECONDS)).isTrue();
            String id = gate.pending().getFirst().id();
            gate.cancelRun("r", run);
            assertThat(gate.pending()).isEmpty();
            assertThat(approvals.pending()).isEmpty();
            assertThat(gate.resolve(id, new ApprovalGate.ApprovalDecision(true, true, ""))).isFalse();
            assertThatThrownBy(() -> answer.get(1, TimeUnit.SECONDS)).hasCauseInstanceOf(CancellationException.class);
            assertThatThrownBy(() -> gate.await(run, "r", "chat", "2", tool, "{}", e -> {}, () -> {}))
                    .isInstanceOf(CancellationException.class);
            assertThat(events).hasSize(2);
            assertThat(events.getLast()).isInstanceOfSatisfying(ApprovalGate.Resolved.class, e -> {
                assertThat(e.conversationId()).isEqualTo("chat");
                assertThat(e.approvalId()).isEqualTo(id);
                assertThat(e.status()).isEqualTo(ApprovalStatus.CANCELLED);
            });
        }
    }

    @Test void orphanedRowsAreCancelledAndExternalCasLossCannotHang() throws Exception {
        var terminal = new AtomicInteger();
        var gate = new ApprovalGate(approvals, Duration.ofMillis(40), Duration.ofSeconds(1), (event, data) -> {
            if (event.equals("approval_resolved")) terminal.incrementAndGet();
        });
        approvals.save(new ToolApprovalRequest("orphan", "old", "c", "id", "write", "x", "{}",
                ToolRiskLevel.MUTATING, ApprovalStatus.PENDING, null, Instant.now(), null));
        assertThat(gate.pending()).isEmpty();
        assertThat(approvals.find("orphan").orElseThrow().status()).isEqualTo(ApprovalStatus.CANCELLED);
        assertThat(terminal.get()).isOne();
        Assertions.assertTimeoutPreemptively(Duration.ofSeconds(2), () ->
                assertThatThrownBy(() -> gate.await("r", "c", "id", tool, "{}", e ->
                        approvals.resolve(e.approvalId(), ApprovalStatus.CANCELLED, null, Instant.now())))
                        .isInstanceOf(CancellationException.class));
    }

    @Test void concurrentCancellationDecisionAndTimeoutEmitOneTerminalEvent() throws Exception {
        var terminal = new CopyOnWriteArrayList<ApprovalGate.Resolved>();
        var gate = new ApprovalGate(approvals, Duration.ofSeconds(2), Duration.ofMillis(5), (event, data) -> {
            if (data instanceof ApprovalGate.Resolved resolved) terminal.add(resolved);
        });
        var run = new ApprovalGate.Run();
        var ready = new CompletableFuture<String>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var answer = executor.submit(() -> gate.await(run, "r", "chat", "x", tool, "{}",
                    e -> ready.complete(e.approvalId()), () -> {}));
            String id = ready.get(1, TimeUnit.SECONDS);
            var approve = executor.submit(() -> gate.resolve(id, new ApprovalGate.ApprovalDecision(true, false, null)));
            var cancel = executor.submit(() -> gate.cancelRun("r", run));
            cancel.get(1, TimeUnit.SECONDS);
            boolean won = approve.get(1, TimeUnit.SECONDS);
            try { answer.get(1, TimeUnit.SECONDS); }
            catch (ExecutionException e) { assertThat(e.getCause()).isInstanceOf(CancellationException.class); }
            assertThat(terminal).hasSize(1);
            assertThat(terminal.getFirst().status()).isEqualTo(won ? ApprovalStatus.APPROVED : ApprovalStatus.CANCELLED);
            assertThat(approvals.pending()).isEmpty();
        }
    }

    @Test void timeoutDoesNotGrantAccess() {
        var gate = new ApprovalGate(approvals, Duration.ofMillis(20));
        assertThat(gate.await("r", "chat", "c", tool, "{}", ignored -> {}).approved()).isFalse();
        assertThat(approvals.list().getFirst().status()).isEqualTo(ApprovalStatus.EXPIRED);
    }
}
