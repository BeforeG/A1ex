package io.a1ex.agent;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.*;
import io.a1ex.common.error.*;
import io.a1ex.common.event.AgentStreamEvent;
import io.a1ex.common.event.AgentStreamEvent.*;
import io.a1ex.common.model.*;
import io.a1ex.common.model.ChatMessage;
import io.a1ex.common.util.*;
import io.a1ex.llm.*;
import io.a1ex.storage.SqliteDatabase;
import io.a1ex.storage.repo.*;
import io.a1ex.tools.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class AgentHarnessService implements AutoCloseable {
    public record Turn(String content, List<String> attachmentDocIds, boolean planMode, boolean enableTools,
                       boolean enableRag, RunApprovalPolicy approvalPolicy, ReasoningEffort reasoningEffort,
                       String clientRequestId) {
        public Turn(String content, List<String> attachmentDocIds, boolean planMode, boolean enableTools, boolean enableRag) {
            this(content, attachmentDocIds, planMode, enableTools, enableRag, null, null, null);
        }
    }
    public record Hooks(RagContextHook rag, MemoryContextHook memory, PostTurnMemoryHook post) {}
    private record ActiveRun(Thread thread, ApprovalGate.Run control) {}

    private static final class RunFailure extends RuntimeException {
        private final String code;
        RunFailure(String code, String message) {
            super(message);
            this.code = code;
        }
    }
    private final Map<String, ActiveRun> runs = new ConcurrentHashMap<>();
    private volatile boolean closed;
    private final Set<String> busy = ConcurrentHashMap.newKeySet();
    private final SqliteDatabase db;
    private final ConversationRepository chats;
    private final MessageRepository messages;
    private final WorkspaceRepository workspaces;
    private final AuditLogRepository audit;
    private final UsageStatRepository usage;
    private final AdaptiveContextManager contexts;
    private final LlmClient client;
    private final ToolRegistry tools;
    private final ToolPolicyEngine policy;
    private final ApprovalGate gate;
    private final Hooks hooks;
    private final int maxSteps;
    private final int maxCalls;

    public AgentHarnessService(SqliteDatabase db, AdaptiveContextManager contexts, LlmClient client,
                               ToolRegistry tools, ToolPolicyEngine policy, ApprovalGate gate, Hooks hooks, int maxSteps, int maxCalls) {
        this.maxCalls = maxCalls;
        this.db = db;
        this.chats = new ConversationRepository(db);
        this.messages = new MessageRepository(db);
        this.workspaces = new WorkspaceRepository(db);
        this.audit = new AuditLogRepository(db);
        this.usage = new UsageStatRepository(db);
        this.contexts = contexts;
        this.client = client;
        this.tools = tools;
        this.policy = policy;
        this.gate = gate;
        this.hooks = hooks;
        this.maxSteps = maxSteps;
    }

    public boolean busy(String conversation) { return busy.contains(conversation); }

    private void checkOpen() {
        if (closed) throw new A1exException(ErrorCode.SERVICE_UNAVAILABLE, "Agent shutting down");
    }

    public String runTurn(String conversation, Turn turn, Consumer<AgentStreamEvent> send, Runnable complete) {
        return runTurn(conversation, turn, send, complete, (id, cancel) -> {}, () -> {});
    }

    public String runTurn(String conversation, Turn turn, Consumer<AgentStreamEvent> send, Runnable complete,
                          BiConsumer<String, Runnable> registered, Runnable heartbeat) {
        checkOpen();
        if (turn.content() == null || turn.content().isBlank()) throw new ValidationException("Message is empty");
        String id = turn.clientRequestId() == null ? Ids.next() : turn.clientRequestId();
        if (!id.matches("[A-Za-z0-9_-]{1,96}")) throw new ValidationException("Invalid clientRequestId");
        var c = contexts.conversation(conversation);
        if (!busy.add(conversation)) throw new A1exException(ErrorCode.CONFLICT, "Conversation already running");
        var control = new ApprovalGate.Run();
        var loop = new Loop(id, c, turn, send, control, heartbeat);
        var thread = Thread.ofVirtual().name("a1ex-turn-" + id).unstarted(() -> {
            try {
                loop.execute();
            } catch (Exception error) {
                try {
                    send.accept(loop.failure(error));
                } catch (CancellationException disconnected) {
                    // The SSE connection is already gone.
                }
            } finally {
                runs.remove(id);
                busy.remove(conversation);
                complete.run();
            }
        });
        var active = new ActiveRun(thread, control);
        try {
            // Keep the database lookup outside the lock. Shutdown must see a fully registered run or none.
            synchronized (runs) {
                checkOpen();
                if (runs.putIfAbsent(id, active) != null) throw new A1exException(ErrorCode.CONFLICT, "Run ID in use");
                // A delayed callback from an old SSE connection must not stop a reused clientRequestId.
                registered.accept(id, () -> cancelRun(id, active));
                thread.start();
            }
            return id;
        } catch (RuntimeException e) {
            runs.remove(id, active);
            busy.remove(conversation);
            throw e;
        }
    }

    public boolean cancelRun(String id) {
        return cancelRun(id, runs.get(id));
    }

    private boolean cancelRun(String id, ActiveRun run) {
        if (run == null || runs.get(id) != run) return false;
        try {
            gate.cancelRun(id, run.control());
        } finally {
            run.thread().interrupt();
        }
        return true;
    }

    @Override public void close() {
        Map<String, ActiveRun> active;
        synchronized (runs) {
            if (closed) return;
            closed = true;
            active = Map.copyOf(runs);
        }
        active.forEach(this::cancelRun);
        // All runs share one grace period, even when a provider ignores interruption.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        for (var run : active.values()) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) break;
            try {
                run.thread().join(Duration.ofNanos(remaining));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private final class Loop {
        final String id;
        final Conversation c;
        final Turn turn;
        final Consumer<AgentStreamEvent> send;
        final StringBuilder text = new StringBuilder();
        final StringBuilder thinking = new StringBuilder();
        final List<ToolCallRecord> calls = new ArrayList<>();
        int input;
        int output;

        final ApprovalGate.Run control;
        final Runnable heartbeat;
        Stage stage = Stage.CONTEXT;
        ReasoningEffort effort;
        int corrections;

        Loop(String id, Conversation c, Turn turn, Consumer<AgentStreamEvent> send, ApprovalGate.Run control,
             Runnable heartbeat) {
            this.id = id;
            this.c = c;
            this.turn = turn;
            this.send = send;
            this.control = control;
            this.heartbeat = heartbeat;
        }

        ErrorEvent failure(Exception error) {
            if (control.cancelled() || error instanceof CancellationException || Thread.currentThread().isInterrupted()) {
                return new ErrorEvent(id, "CANCELLED", "已停止生成。", stage, null, false);
            }
            if (error instanceof RunFailure known) {
                return new ErrorEvent(id, known.code, known.getMessage(), stage, null, false);
            }
            if (stage == Stage.LLM) {
                var model = ModelFailure.classify(error);
                return new ErrorEvent(id, model.code().name(), model.getMessage(), stage, model.httpStatus(), model.retryable());
            }
            String code = error instanceof A1exException e ? e.code().name() : "RUN_FAILED";
            String message = switch (stage) {
                case CONTEXT -> "无法准备会话，请检查模型、工作区和知识库设置。";
                case TOOL -> "工具调用失败，请检查参数和权限。";
                case APPROVAL -> "工具审批未能完成，操作已停止。";
                case PERSIST -> "保存会话失败，请检查数据目录和磁盘空间。";
                case LLM -> throw new IllegalStateException();
            };
            return new ErrorEvent(id, code, message, stage, null, false);
        }

        void execute() {
            long start = System.nanoTime();
            var user = new ChatMessage(Ids.next(), c.id(), MessageRole.USER, turn.content(), null,
                    List.of(), List.of(), 0, 0, Instant.now());
            var initial = contexts.assemble(c, "", "");
            if (!initial.provider().enabled()) throw new RunFailure("PROVIDER_DISABLED", "模型提供商已停用，请在设置中启用。");
            var profile = initial.profile();
            var workspace = Optional.ofNullable(c.workspaceId()).flatMap(workspaces::find).orElse(null);
            var mode = ToolPolicyEngine.effective(workspace, turn.approvalPolicy() == null ? c.approvalPolicy() : turn.approvalPolicy());
            effort = turn.reasoningEffort() == null ? c.reasoningEffort() : turn.reasoningEffort();
            if (effort != null && !profile.supportedReasoningEfforts().contains(effort)) {
                throw new RunFailure("UNSUPPORTED_EFFORT", "当前模型不支持所选思考强度，请改用模型默认设置。");
            }
            control.check();
            stage = Stage.PERSIST;
            messages.save(user);
            stage = Stage.CONTEXT;
            send.accept(new RunStarted(id, c.id(), profile.modelId(),
                    initial.estimatedTokens() + 4 + TokenEstimator.estimate(turn.content()), profile.contextWindow(), mode, effort));
            control.check();
            var rag = (turn.enableRag() ? hooks.rag() : RagContextHook.NONE)
                    .retrieve(c, turn.content(), Objects.requireNonNullElse(turn.attachmentDocIds(), List.of()));
            String memory = hooks.memory().recall(c, turn.content());
            var compact = contexts.compact(c.id(), false, memory, rag.context());
            if (compact.compacted()) send.accept(new ContextCompacted(id, compact.beforeTokens(),
                    compact.afterTokens(), AdaptiveContextManager.trim(compact.summaryText(), 300)));
            if (!rag.citations().isEmpty()) send.accept(new RagCitations(id, rag.citations()));
            var ctx = contexts.assemble(contexts.conversation(c.id()), memory, rag.context());
            var prompt = new ArrayList<>(ctx.prompt());
            var toolContext = new ToolContext(c.id(), id, workspace, mode);
            if (turn.planMode()) {
                var plan = plan(ctx);
                send.accept(new PlanUpdate(id, plan));
                prompt.addLast(UserMessage.from("Follow this plan: " + JsonCodec.write(plan)));
            }
            for (int step = 0; step < maxSteps; step++) {
                control.check();
                stage = Stage.TOOL;
                var specs = turn.enableTools() && profile.supportsTools() ? tools.specifications()
                        : List.<dev.langchain4j.agent.tool.ToolSpecification>of();
                int previous = text.length();
                stage = Stage.LLM;
                var reply = client.stream(new LlmClient.Request(ctx.provider(), profile, List.copyOf(prompt), specs, effort),
                        delta -> {
                            text.append(delta);
                            send.accept(new Token(id, delta));
                        }, delta -> {
                            thinking.append(delta);
                            send.accept(new Thinking(id, delta));
                        });
                control.check();
                input += reply.promptTokens();
                output += reply.completionTokens();
                var ai = reply.message();
                if (!ai.hasToolExecutionRequests()) {
                    if (text.length() == previous && ai.text() != null) {
                        var splitter = new ThinkingStreamSplitter(delta -> {
                            text.append(delta);
                            send.accept(new Token(id, delta));
                        }, ignored -> {});
                        splitter.accept(ai.text());
                        splitter.finish();
                    }
                    stage = Stage.PERSIST;
                    finish(start, ctx, user, rag.citations(), mode);
                    return;
                }
                stage = Stage.TOOL;
                prompt.add(ai);
                for (var call : ai.toolExecutionRequests()) {
                    control.check();
                    if (calls.size() >= maxCalls) throw new RunFailure("TOOL_LIMIT", "已达到本轮工具调用上限，请分步操作。");
                    var view = specs.stream().anyMatch(s -> s.name().equals(call.name())) ? tools.view(call.name()) : null;
                    String result = invoke(toolContext, call, view, profile.maxToolResultChars());
                    prompt.add(ToolExecutionResultMessage.from(call, result));
                }
            }
            throw new RunFailure("STEP_LIMIT", "已达到模型推理轮次上限，请缩小任务范围。");
        }

        List<Step> plan(AdaptiveContextManager.Context ctx) {
            try {
                var request = new LlmClient.Request(ctx.provider(), ctx.profile(), List.of(
                        SystemMessage.from("Return only a JSON array of up to 6 brief step titles in the user's language."),
                        UserMessage.from(turn.content())), List.of(), effort);
                var reply = client.stream(request, ignored -> {}, ignored -> {});
                input += reply.promptTokens();
                output += reply.completionTokens();
                var array = JsonCodec.read(reply.message().text(), JsonNode.class);
                var result = new ArrayList<Step>();
                for (var node : array) {
                    String title = node.isTextual() ? node.asText() : node.path("title").asText();
                    if (!title.isBlank()) result.add(new Step(result.size(), AdaptiveContextManager.trim(title, 150), "PENDING"));
                    if (result.size() == 6) break;
                }
                if (!result.isEmpty()) return result;
            } catch (RuntimeException ignored) {
                control.check();
            }
            return List.of(new Step(0, "分析需求", "PENDING"), new Step(1, "执行并核验结果", "PENDING"));
        }

        String invoke(ToolContext context, ToolExecutionRequest call, ToolRegistry.View view, int limit) {
            long start = System.nanoTime();
            long wait = 0;
            String safe = SecretMasker.redact(Objects.requireNonNullElse(call.arguments(), "{}"));
            String result;
            boolean ok = false;
            boolean allowed = false;
            boolean invalid = false;
            ToolRiskLevel risk = view == null ? ToolRiskLevel.EXTERNAL : view.riskLevel();
            Map<String, Object> args = null;
            try {
                args = JsonCodec.read(Objects.requireNonNullElse(call.arguments(), "{}"), new TypeReference<>() {});
            } catch (IllegalArgumentException ignored) {
                // Malformed JSON is never executed or echoed.
                safe = "{}";
            }
            if (view != null && args != null) risk = policy.risk(view, args);
            send.accept(new ToolCallStart(id, call.id(), call.name(), safe, risk));
            if (view == null) {
                result = "工具不可用，请仅使用本轮提供的工具。";
                invalid = true;
            } else if (args == null) {
                result = "参数必须是 JSON 对象，请按工具定义修正。";
                invalid = true;
            } else {
                var tool = tools.require(call.name());
                var action = policy.decide(context, view, args);
                allowed = action == ToolPolicyEngine.Action.ALLOW;
                if (action == ToolPolicyEngine.Action.ASK) {
                    stage = Stage.APPROVAL;
                    long waitingSince = System.nanoTime();
                    var decision = gate.await(control, id, c.id(), call.id(), view, safe, send::accept, heartbeat);
                    wait = (System.nanoTime() - waitingSince) / 1_000_000;
                    control.check();
                    stage = Stage.TOOL;
                    allowed = decision.approved();
                    if (allowed && decision.rememberForSession()) policy.remember(context, view, args);
                }
                result = "操作未获批准，请勿重试此操作。";
                if (allowed) {
                    try {
                        if (tools.require(call.name()) != tool || !tools.view(call.name()).equals(view)) {
                            throw new SecurityViolationException("Tool changed");
                        }
                        var workspace = context.workspace();
                        if (workspace != null && workspaces.find(workspace.id()).filter(workspace::equals).isEmpty()) {
                            throw new SecurityViolationException("Workspace changed");
                        }
                        control.check();
                        result = tool.execute(context, args);
                        ok = true;
                    } catch (InterruptedException | CancellationException e) {
                        throw new CancellationException();
                    } catch (ValidationException | IllegalArgumentException e) {
                        invalid = true;
                        result = "参数校验失败，请检查必填字段、类型和格式。";
                        if (tool instanceof ScheduleTool) {
                            result = "请检查 action、taskId、名称、提示词和时间。cron 需 5 或 6 段，runAt 需带时区的 ISO-8601 时间。";
                        }
                    } catch (SecurityViolationException e) {
                        result = "安全策略已阻止操作，请检查工作区和工具授权。";
                    } catch (ResourceNotFoundException e) {
                        result = "找不到目标，请先查询可用资源并核对 ID。";
                        invalid = true;
                    } catch (Exception e) {
                        result = "工具执行失败，请检查本地服务和资源是否可用。";
                    }
                }
            }
            control.check();
            result = AdaptiveContextManager.trim(SecretMasker.redact(result), limit);
            String preview = AdaptiveContextManager.trim(result, 600);
            long elapsed = (System.nanoTime() - start) / 1_000_000;
            calls.add(new ToolCallRecord(call.id(), call.name(), safe, risk, ok, preview, elapsed, wait));
            audit.save(new AuditLogEntry(Ids.next(), call.name(), id, allowed ? "invoked" : "denied", ok, Instant.now()));
            send.accept(new ToolCallResult(id, call.id(), call.name(), ok, preview, elapsed, wait));
            if (invalid && ++corrections > 1) throw new RunFailure("TOOL_INVALID", result);
            return result;
        }

        void finish(long start, AdaptiveContextManager.Context ctx, ChatMessage user, List<RagCitation> citations, RunApprovalPolicy mode) {
            var assistant = new ChatMessage(Ids.next(), c.id(), MessageRole.ASSISTANT, text.toString(),
                    thinking.toString(), calls, citations, input, output, Instant.now());
            control.check();
            db.transaction(() -> {
                messages.save(assistant);
                chats.touch(c.id(), ctx.estimatedTokens() + TokenEstimator.estimate(assistant.content()), assistant.createdAt());
                usage.add(new UsageStat(ctx.provider().id(), ctx.profile().modelId(), LocalDate.now(), input, output,
                        ModelPricing.estimate(ctx.provider().providerType(), ctx.profile().modelId(), input, output)));
                audit.save(new AuditLogEntry(Ids.next(), "agent.turn", c.id(), id, true, Instant.now()));
                return null;
            });
            var insights = mode == RunApprovalPolicy.READ_ONLY ? List.<Insight>of() : extract(user, assistant);
            control.check();
            if (!insights.isEmpty()) send.accept(new MemoryExtracted(id, insights.size(), insights));
            send.accept(new Done(id, assistant.id(), input, output, input + output, (System.nanoTime() - start) / 1_000_000));
        }

        List<Insight> extract(ChatMessage user, ChatMessage assistant) {
            var extraction = new FutureTask<>(() -> hooks.post().extract(c, user, assistant));
            Thread.startVirtualThread(extraction);
            try {
                return extraction.get(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                extraction.cancel(true);
                throw new CancellationException();
            } catch (ExecutionException | TimeoutException failure) {
                extraction.cancel(true);
                audit.save(new AuditLogEntry(Ids.next(), "memory.extract", c.id(), id, false, Instant.now()));
                return List.of();
            }
        }
    }
}
