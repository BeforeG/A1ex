package io.a1ex.tools;

import io.a1ex.common.model.*;
import io.a1ex.storage.*;
import io.a1ex.storage.repo.ToolApprovalRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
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

    @Test void timeoutDoesNotGrantAccess() {
        var gate = new ApprovalGate(approvals, Duration.ofMillis(20));
        assertThat(gate.await("r", "chat", "c", tool, "{}", ignored -> {}).approved()).isFalse();
        assertThat(approvals.list().getFirst().status()).isEqualTo(ApprovalStatus.EXPIRED);
    }
}
