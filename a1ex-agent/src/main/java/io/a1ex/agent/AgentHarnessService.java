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
import java.util.function.Consumer;

public final class AgentHarnessService implements AutoCloseable {
    public record Turn(String content, List<String> attachmentDocIds, boolean planMode, boolean enableTools, boolean enableRag) {}
    public record Hooks(RagContextHook rag, MemoryContextHook memory, PostTurnMemoryHook post) {}
    private record ActiveRun(Thread thread) {}
    private final Map<String, ActiveRun> runs = new ConcurrentHashMap<>();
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

    public AgentHarnessService(SqliteDatabase db, AdaptiveContextManager contexts, LlmClient client,
                               ToolRegistry tools, ToolPolicyEngine policy, ApprovalGate gate, Hooks hooks, int maxSteps) {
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

    public String runTurn(String conversation, Turn turn, Consumer<AgentStreamEvent> send, Runnable complete) {
        if (turn.content() == null || turn.content().isBlank()) throw new ValidationException("Message is empty");
        var c = contexts.conversation(conversation);
        if (!busy.add(conversation)) throw new A1exException(ErrorCode.CONFLICT, "Conversation already running");
        String id = Ids.next();
        var thread = Thread.ofVirtual().name("a1ex-turn-" + id).unstarted(() -> {
            try {
                new Loop(id, c, turn, send).execute();
            } catch (Exception error) {
                boolean cancelled = error instanceof CancellationException || Thread.currentThread().isInterrupted();
                send.accept(new ErrorEvent(id, cancelled ? "CANCELLED" :
                        error instanceof A1exException ae ? ae.code().name() : "RUN_FAILED",
                        cancelled ? "Run cancelled" : "Agent run failed"));
            } finally {
                runs.remove(id);
                busy.remove(conversation);
                complete.run();
            }
        });
        runs.put(id, new ActiveRun(thread));
        thread.start();
        return id;
    }

    public boolean cancelRun(String id) {
        var run = runs.get(id);
        if (run == null) return false;
        run.thread().interrupt();
        return true;
    }

    @Override public void close() {
        var active = List.copyOf(runs.values());
        active.forEach(r -> r.thread().interrupt());
        for (var run : active) {
            try {
                run.thread().join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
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

        Loop(String id, Conversation c, Turn turn, Consumer<AgentStreamEvent> send) {
            this.id = id;
            this.c = c;
            this.turn = turn;
            this.send = send;
        }

        void execute() {
            long start = System.nanoTime();
            var user = new ChatMessage(Ids.next(), c.id(), MessageRole.USER, turn.content(), null,
                    List.of(), List.of(), 0, 0, Instant.now());
            var initial = contexts.assemble(c, "", "");
            if (!initial.provider().enabled()) throw new ValidationException("Provider disabled");
            checkCancelled();
            messages.save(user);
            var profile = initial.profile();
            send.accept(new RunStarted(id, c.id(), profile.modelId(),
                    initial.estimatedTokens() + 4 + TokenEstimator.estimate(turn.content()), profile.contextWindow()));
            checkCancelled();
            var rag = (turn.enableRag() ? hooks.rag() : RagContextHook.NONE)
                    .retrieve(c, turn.content(), Objects.requireNonNullElse(turn.attachmentDocIds(), List.of()));
            String memory = hooks.memory().recall(c, turn.content());
            var compact = contexts.compact(c.id(), false, memory, rag.context());
            if (compact.compacted()) send.accept(new ContextCompacted(id, compact.beforeTokens(),
                    compact.afterTokens(), AdaptiveContextManager.trim(compact.summaryText(), 300)));
            if (!rag.citations().isEmpty()) send.accept(new RagCitations(id, rag.citations()));
            var ctx = contexts.assemble(contexts.conversation(c.id()), memory, rag.context());
            var prompt = new ArrayList<>(ctx.prompt());
            var workspace = Optional.ofNullable(c.workspaceId()).flatMap(workspaces::find).orElse(null);
            var toolContext = new ToolContext(c.id(), id, workspace);
            if (turn.planMode()) {
                var plan = plan(ctx);
                send.accept(new PlanUpdate(id, plan));
                prompt.addLast(UserMessage.from("Follow this plan: " + JsonCodec.write(plan)));
            }
            for (int step = 0; step < maxSteps; step++) {
                checkCancelled();
                var specs = turn.enableTools() && profile.supportsTools() ? tools.specifications()
                        : List.<dev.langchain4j.agent.tool.ToolSpecification>of();
                int previous = text.length();
                var reply = client.stream(new LlmClient.Request(ctx.provider(), profile, List.copyOf(prompt), specs),
                        delta -> {
                            text.append(delta);
                            send.accept(new Token(id, delta));
                        }, delta -> {
                            thinking.append(delta);
                            send.accept(new Thinking(id, delta));
                        });
                checkCancelled();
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
                    finish(start, ctx, user, rag.citations());
                    return;
                }
                prompt.add(ai);
                for (var call : ai.toolExecutionRequests()) {
                    checkCancelled();
                    if (calls.size() >= maxSteps || specs.stream().noneMatch(s -> s.name().equals(call.name()))) {
                        throw new SecurityViolationException("Tool unavailable");
                    }
                    String result = invoke(toolContext, call, profile.maxToolResultChars());
                    prompt.add(ToolExecutionResultMessage.from(call, result));
                }
            }
            throw new ExternalServiceException("Agent step limit reached");
        }

        List<Step> plan(AdaptiveContextManager.Context ctx) {
            try {
                var request = new LlmClient.Request(ctx.provider(), ctx.profile(), List.of(
                        SystemMessage.from("Return only a JSON array of up to 6 brief step titles in the user's language."),
                        UserMessage.from(turn.content())), List.of());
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
                checkCancelled();
            }
            return List.of(new Step(0, "分析需求", "PENDING"), new Step(1, "执行并核验结果", "PENDING"));
        }

        String invoke(ToolContext context, ToolExecutionRequest call, int limit) {
            long start = System.nanoTime();
            var tool = tools.require(call.name());
            var view = tools.view(call.name());
            String args = Objects.requireNonNullElse(call.arguments(), "{}");
            String safe = SecretMasker.redact(args);
            send.accept(new ToolCallStart(id, call.id(), call.name(), safe, view.riskLevel()));
            var action = policy.decide(context, view, args);
            boolean allowed = action == ToolPolicyEngine.Action.ALLOW;
            if (action == ToolPolicyEngine.Action.ASK) {
                var decision = gate.await(id, c.id(), call.id(), view, safe, send::accept);
                allowed = decision.approved();
                if (allowed && decision.rememberForSession()) policy.remember(context, view, args);
            }
            checkCancelled();
            String result = "Execution denied";
            boolean ok = false;
            if (allowed) {
                try {
                    if (tools.require(call.name()) != tool || !tools.view(call.name()).equals(view)) {
                        throw new SecurityViolationException("Tool changed");
                    }
                    var workspace = context.workspace();
                    if (workspace != null && workspaces.find(workspace.id()).filter(workspace::equals).isEmpty()) {
                        throw new SecurityViolationException("Workspace changed");
                    }
                    result = tool.execute(context, JsonCodec.read(args, new TypeReference<>() {}));
                    ok = true;
                } catch (InterruptedException | CancellationException e) {
                    throw new CancellationException();
                } catch (Exception e) {
                    result = "Tool execution failed";
                }
            }
            checkCancelled();
            result = AdaptiveContextManager.trim(SecretMasker.redact(result), limit);
            String preview = AdaptiveContextManager.trim(result, 600);
            long elapsed = (System.nanoTime() - start) / 1_000_000;
            calls.add(new ToolCallRecord(call.id(), call.name(), safe, view.riskLevel(), ok, preview, elapsed));
            audit.save(new AuditLogEntry(Ids.next(), call.name(), id, allowed ? "invoked" : "denied", ok, Instant.now()));
            send.accept(new ToolCallResult(id, call.id(), call.name(), ok, preview, elapsed));
            return result;
        }

        void finish(long start, AdaptiveContextManager.Context ctx, ChatMessage user, List<RagCitation> citations) {
            var assistant = new ChatMessage(Ids.next(), c.id(), MessageRole.ASSISTANT, text.toString(),
                    thinking.toString(), calls, citations, input, output, Instant.now());
            checkCancelled();
            db.transaction(() -> {
                messages.save(assistant);
                chats.touch(c.id(), ctx.estimatedTokens() + TokenEstimator.estimate(assistant.content()), assistant.createdAt());
                usage.add(new UsageStat(ctx.provider().id(), ctx.profile().modelId(), LocalDate.now(), input, output,
                        ModelPricing.estimate(ctx.provider().providerType(), ctx.profile().modelId(), input, output)));
                audit.save(new AuditLogEntry(Ids.next(), "agent.turn", c.id(), id, true, Instant.now()));
                return null;
            });
            var extraction = new FutureTask<>(() -> hooks.post().extract(c, user, assistant));
            Thread.startVirtualThread(extraction);
            List<Insight> insights = List.of();
            try {
                insights = extraction.get(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                extraction.cancel(true);
                throw new CancellationException();
            } catch (ExecutionException | TimeoutException failure) {
                extraction.cancel(true);
                audit.save(new AuditLogEntry(Ids.next(), "memory.extract", c.id(), id, false, Instant.now()));
            }
            if (!insights.isEmpty()) send.accept(new MemoryExtracted(id, insights.size(), insights));
            send.accept(new Done(id, assistant.id(), input, output, input + output, (System.nanoTime() - start) / 1_000_000));
        }
    }
}
