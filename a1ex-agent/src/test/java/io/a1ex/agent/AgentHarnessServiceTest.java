package io.a1ex.agent;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.*;
import io.a1ex.common.error.A1exException;
import io.a1ex.common.error.ErrorCode;
import io.a1ex.common.event.AgentStreamEvent;
import io.a1ex.common.event.AgentStreamEvent.*;
import io.a1ex.common.model.*;
import io.a1ex.common.model.ChatMessage;
import io.a1ex.llm.*;
import io.a1ex.storage.*;
import io.a1ex.storage.repo.*;
import io.a1ex.tools.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class AgentHarnessServiceTest {
    @TempDir Path root;
    SqliteDatabase db;
    DataDirectoryLayout paths;
    ToolRegistry tools;
    ApprovalGate gate;
    AgentHarnessService agent;
    ConversationRepository chats;
    ProviderRepository providers;
    MessageRepository messages;
    final List<AgentStreamEvent> events = new CopyOnWriteArrayList<>();
    final CountDownLatch done = new CountDownLatch(1);
    final BlockingQueue<ApprovalRequired> pending = new LinkedBlockingQueue<>();

    @BeforeEach void setup() throws Exception {
        paths = new DataDirectoryLayout(root.resolve("data"));
        db = new SqliteDatabase(paths);
        new SchemaMigrator(db).migrate();
        providers = new ProviderRepository(db);
        new DefaultDataSeeder(db, providers, new PersonaRepository(db)).seed();
        new WorkspaceRepository(db).save(new Workspace("w", "test", root.toRealPath().toString(), "",
                ApprovalPolicy.ASK_BEFORE_RUN, null));
        chats = new ConversationRepository(db);
        chats.save(new Conversation("c", "demo", "w", "deepseek", "deepseek-chat", null, null, null, null,
                0, 0, false, Instant.EPOCH, Instant.EPOCH));
        messages = new MessageRepository(db);
        tools = new ToolRegistry(new ToolSettingsRepository(db));
        BuiltinTools.register(tools, new FileSnapshotManager(paths, new FileSnapshotRepository(db)));
        gate = new ApprovalGate(new ToolApprovalRepository(db), Duration.ofSeconds(5));
    }

    @AfterEach void close() {
        if (agent != null) agent.close();
        db.close();
    }

    void initialize(LlmClient client) {
        var ctx = new AdaptiveContextManager(chats, messages, providers, new PersonaRepository(db),
                new WorkspaceRepository(db), new ModelProfileRegistry(), client, paths);
        agent = new AgentHarnessService(db, ctx, client, tools, new ToolPolicyEngine(), gate,
                new AgentHarnessService.Hooks(RagContextHook.NONE, MemoryContextHook.NONE, PostTurnMemoryHook.NONE), 3, 12);
    }

    String run(LlmClient client, boolean plan) {
        initialize(client);
        return agent.runTurn("c", new AgentHarnessService.Turn("go", List.of(), plan, true, true), event -> {
            events.add(event);
            if (event instanceof ApprovalRequired approval) pending.add(approval);
        }, done::countDown);
    }

    LlmClient.Result writeRequest() {
        var tool = ToolExecutionRequest.builder().name("write_file").id("call")
                .arguments("{\"path\":\"demo.txt\",\"content\":\"hello\"}").build();
        return new LlmClient.Result(AiMessage.from(List.of(tool)), 10, 3);
    }

    @Test void planApprovalAndReActResumePersistEntireTurn() throws Exception {
        var step = new AtomicInteger();
        run((r, token, thought) -> {
            assertThat(Thread.currentThread().isVirtual()).isTrue();
            if (r.tools().isEmpty()) return new LlmClient.Result(AiMessage.from("[\"write\",\"verify\"]"), 1, 1);
            if (step.getAndIncrement() == 0) return writeRequest();
            assertThat(r.messages().getLast()).isInstanceOf(ToolExecutionResultMessage.class);
            thought.accept("check");
            token.accept("done");
            return new LlmClient.Result(AiMessage.from("done"), 14, 2);
        }, true);
        var approval = pending.poll(4, TimeUnit.SECONDS);
        assertThat(approval).isNotNull();
        assertThat(new ToolApprovalRepository(db).pending().getFirst().conversationId()).isEqualTo("c");
        assertThat(root.resolve("demo.txt")).doesNotExist();
        assertThat(gate.resolve(approval.approvalId(), new ApprovalGate.ApprovalDecision(true, false, ""))).isTrue();
        assertThat(done.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(events).extracting(AgentStreamEvent::eventName).containsExactly("run_started", "plan_update",
                "tool_call_start", "approval_required", "tool_call_result", "thinking", "token", "done");
        assertThat(root.resolve("demo.txt")).hasContent("hello");
        assertThat(messages.list()).hasSize(2);
        var answer = messages.list().getLast();
        assertThat(answer.thinking()).isEqualTo("check");
        assertThat(answer.toolCalls().getFirst().success()).isTrue();
        assertThat(answer.promptTokens()).isEqualTo(25);
        var usage = new UsageStatRepository(db).list().getFirst();
        assertThat(usage.completionTokens()).isEqualTo(6);
        assertThat(usage.estimatedCostUsd()).isEqualByComparingTo("0.00000952");
        assertThat(new AuditLogRepository(db).list()).hasSize(2);
    }

    @Test void cancellingPendingApprovalNeverWrites() throws Exception {
        String id = run((r, t, h) -> writeRequest(), false);
        assertThat(pending.poll(3, TimeUnit.SECONDS)).isNotNull();
        assertThat(agent.cancelRun(id)).isTrue();
        assertThat(done.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(events.getLast()).isInstanceOfSatisfying(ErrorEvent.class, e -> assertThat(e.code()).isEqualTo("CANCELLED"));
        assertThat(new ToolApprovalRepository(db).list().getFirst().status()).isEqualTo(ApprovalStatus.CANCELLED);
        assertThat(root.resolve("demo.txt")).doesNotExist();
        assertThat(agent.cancelRun(id)).isFalse();
    }

    @Test void closeCancelsPendingAndRejectsNewTurnsBeforeLookingUpTheConversation() throws Exception {
        run((r, t, h) -> writeRequest(), false);
        assertThat(pending.poll(3, TimeUnit.SECONDS)).isNotNull();
        agent.close();
        agent.close();
        assertThat(gate.pending()).isEmpty();
        assertThat(agent.busy("c")).isFalse();
        assertThat(done.getCount()).isZero();
        var late = new AgentHarnessService.Turn("late", List.of(), false, true, true);
        assertThatThrownBy(() -> agent.runTurn("missing", late, events::add, () -> {}))
                .isInstanceOfSatisfying(A1exException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
    }

    @Test void staleDisconnectCannotCancelNextRunWithSameClientId() throws Exception {
        initialize((r, t, h) -> writeRequest());
        var turn = new AgentHarnessService.Turn("go", List.of(), false, true, true, null, null, "repeat");
        var disconnect = new CompletableFuture<Runnable>();
        agent.runTurn("c", turn, events::add, done::countDown, (id, stop) -> {
            disconnect.complete(stop);
            stop.run(); // Even before the virtual thread starts, cancellation must take effect.
        }, () -> {});
        assertThat(done.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(messages.list()).isEmpty();
        assertThat(events.getLast()).isInstanceOfSatisfying(ErrorEvent.class, e -> assertThat(e.code()).isEqualTo("CANCELLED"));
        var finished = new CountDownLatch(1);
        agent.runTurn("c", turn, event -> {
            if (event instanceof ApprovalRequired approval) pending.add(approval);
        }, finished::countDown);
        var approval = pending.poll(3, TimeUnit.SECONDS);
        assertThat(approval).isNotNull();
        disconnect.get(1, TimeUnit.SECONDS).run();
        assertThat(gate.pending()).extracting(ToolApprovalRequest::id).containsExactly(approval.approvalId());
        assertThat(agent.cancelRun("repeat")).isTrue();
        assertThat(finished.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(gate.pending()).isEmpty();
    }

    @Test void interruptStopsStreamingClient() throws Exception {
        var started = new CountDownLatch(1);
        String id = run((r, t, h) -> {
            started.countDown();
            try {
                Thread.sleep(10000);
            } catch (InterruptedException e) {
                throw new CancellationException();
            }
            return writeRequest();
        }, false);
        assertThat(started.await(3, TimeUnit.SECONDS)).isTrue();
        agent.cancelRun(id);
        assertThat(done.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(events.getLast()).isInstanceOf(ErrorEvent.class);
    }

    @Test void automaticCompactionAdvancesWatermarkBeforeStreaming() throws Exception {
        providers.save(new ProviderConfig("deepseek", "D", ProviderType.DEEPSEEK, AuthMode.API_KEY, "https://example.org",
                "deepseek-chat", Map.of(), 1024, true, true));
        for (int i = 0; i < 4; i++) {
            messages.save(new ChatMessage("old" + i, "c", MessageRole.USER, "文".repeat(300),
                    null, null, null, 0, 0, Instant.EPOCH.plusSeconds(i)));
        }
        run((r, token, h) -> {
            token.accept("summary");
            return new LlmClient.Result(AiMessage.from("summary"), 2, 1);
        }, false);
        assertThat(done.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(events).extracting(AgentStreamEvent::eventName).containsExactly("run_started", "context_compacted", "token", "done");
        assertThat(chats.find("c").orElseThrow().summaryUpToMsgId()).isEqualTo("old1");
    }

    @Test void modelFailureCannotExposeRawPayload() throws Exception {
        run((r, t, h) -> { throw new dev.langchain4j.exception.HttpException(401, "sk-private private-body"); }, false);
        assertThat(done.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(events.getLast()).isInstanceOfSatisfying(ErrorEvent.class, error -> {
            assertThat(error.stage()).isEqualTo(Stage.LLM);
            assertThat(error.httpStatus()).isEqualTo(401);
            assertThat(error.retryable()).isFalse();
            assertThat(error.message()).contains("密钥").doesNotContain("private");
        });
    }

    @Test void unknownToolGetsOneSafeCorrection() throws Exception {
        var attempts = new AtomicInteger();
        run((r, t, h) -> {
            if (attempts.getAndIncrement() == 0) {
                return new LlmClient.Result(AiMessage.from(List.of(ToolExecutionRequest.builder()
                        .id("invalid").name("unknown").arguments("{}").build())), 5, 2);
            }
            var reply = (ToolExecutionResultMessage) r.messages().getLast();
            assertThat(reply.id()).isEqualTo("invalid");
            assertThat(reply.text()).contains("工具不可用");
            return new LlmClient.Result(AiMessage.from("ok"), 2, 1);
        }, false);
        assertThat(done.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(events.getLast()).isInstanceOf(Done.class);
        assertThat(messages.list().getLast().toolCalls().getFirst().success()).isFalse();
    }

    @Test void invalidToolParametersCannotRetryIndefinitely() throws Exception {
        run((r, t, h) -> new LlmClient.Result(AiMessage.from(List.of(ToolExecutionRequest.builder()
                .id("invalid").name("read_file").arguments("{}").build())), 5, 2), false);
        assertThat(done.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(events.stream().filter(ToolCallResult.class::isInstance)).hasSize(2);
        assertThat(events.getLast()).isInstanceOfSatisfying(ErrorEvent.class, e -> {
            assertThat(e.code()).isEqualTo("TOOL_INVALID");
            assertThat(e.stage()).isEqualTo(Stage.TOOL);
        });
    }

    @Test void oneBatchHasIndependentToolLimit() throws Exception {
        var many = java.util.stream.IntStream.range(0, 13).mapToObj(i -> ToolExecutionRequest.builder()
                .id("call" + i).name("current_time").arguments("{}").build()).toList();
        run((r, t, h) -> new LlmClient.Result(AiMessage.from(many), 2, 4), false);
        assertThat(done.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(events.getLast()).isInstanceOfSatisfying(ErrorEvent.class,
                e -> assertThat(e.code()).isEqualTo("TOOL_LIMIT"));
    }

    @Test void repeatedCallsTerminateAtStepLimit() throws Exception {
        run((r, t, h) -> new LlmClient.Result(AiMessage.from(List.of(ToolExecutionRequest.builder()
                .id("call").name("current_time").arguments("{}").build())), 1, 1), false);
        assertThat(done.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(events.stream().filter(ToolCallResult.class::isInstance)).hasSize(3);
        assertThat(events.getLast()).isInstanceOf(ErrorEvent.class);
    }
}
