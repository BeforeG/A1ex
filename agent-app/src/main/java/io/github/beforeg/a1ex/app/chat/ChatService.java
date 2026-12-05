package io.github.beforeg.a1ex.app.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.PartialThinking;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import io.github.beforeg.a1ex.app.conversation.ConversationService;
import io.github.beforeg.a1ex.app.image.ImageStore;
import io.github.beforeg.a1ex.app.memory.MemoryExtractionService;
import io.github.beforeg.a1ex.app.memory.MemoryProfileService;
import io.github.beforeg.a1ex.app.plan.Plan;
import io.github.beforeg.a1ex.app.plan.PlanApprovalService;
import io.github.beforeg.a1ex.app.plan.PlanException;
import io.github.beforeg.a1ex.app.plan.PlanService;
import io.github.beforeg.a1ex.app.tool.ToolApprovalService;
import io.github.beforeg.a1ex.core.chat.MessageRole;
import io.github.beforeg.a1ex.core.context.ContextAssembler;
import io.github.beforeg.a1ex.core.context.HistorySummarizer;
import io.github.beforeg.a1ex.core.model.ModelSettings;
import io.github.beforeg.a1ex.core.tool.A1exTool;
import io.github.beforeg.a1ex.core.tool.PermissionPolicy;
import io.github.beforeg.a1ex.core.tool.ToolGate;
import io.github.beforeg.a1ex.core.tool.ToolPreview;
import io.github.beforeg.a1ex.core.tool.ToolRegistry;
import io.github.beforeg.a1ex.infra.conversation.MessageRepository;
import io.github.beforeg.a1ex.infra.db.UserContext;
import io.github.beforeg.a1ex.infra.image.MessageImageRepository;
import io.github.beforeg.a1ex.infra.plan.PlanRepository;
import io.github.beforeg.a1ex.infra.plan.PlanStatus;
import io.github.beforeg.a1ex.infra.plan.StepStatus;
import io.github.beforeg.a1ex.infra.plan.StoredPlan;
import io.github.beforeg.a1ex.infra.plan.StoredStep;
import io.github.beforeg.a1ex.infra.settings.KnowledgeSettings;
import io.github.beforeg.a1ex.infra.tool.ToolAuditRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 流式对话与 Agent 循环。
 *
 * <p>一次回答的生命周期：保存用户消息 → 组装上下文（带工具定义）→ 流式调用模型 → 若模型要调用工具，先过 {@link ToolGate}，执行后把结果放回上下文再问一轮 →
 * 直到模型不再要工具或到达步数上限 → 保存助手消息 → 发 {@code done}。
 *
 * <p>限流重试只在这种情况下做：某一轮在吐出第一个 token 之前就失败了（429/5xx）；已经流出去的内容不重试。
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    /** 一轮对话最多调用模型多少次（含工具往返）。 */
    static final int MAX_STEPS = 15;

    /** 计划模式最多调用模型多少次（步数 × 工具往返）。 */
    static final int MAX_PLAN_MODEL_CALLS = 40;

    /** 计划模式估算 token 上限；按「字符数 / 2」估算，不是精确计费值。 */
    static final long MAX_PLAN_TOKENS = 40_000;

    /** 历史超过这么多条才生成摘要。 */
    private static final int SUMMARY_THRESHOLD = 30;

    /** 单次响应最多等多久。 */
    private static final long RESPONSE_TIMEOUT_MINUTES = 5;

    /** 单轮最多尝试次数。 */
    private static final int MAX_ATTEMPTS = 3;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ConversationService conversations;
    private final MessageRepository messages;
    private final ModelSettingsResolver resolver;
    private final ToolRegistry tools;
    private final PermissionPolicy permissionPolicy;
    private final ToolApprovalService approvals;
    private final ToolAuditRepository audit;
    private final KnowledgeRetriever knowledgeRetriever;
    private final KnowledgeSettings knowledgeSettings;
    private final MemoryExtractionService memoryExtraction;
    private final MemoryProfileService memoryProfile;
    private final PlanService planService;
    private final PlanApprovalService planApprovals;
    private final PlanRepository planRepository;
    private final ImageStore imageStore;
    private final MessageImageRepository messageImages;
    private final Map<String, ChatRun> runs = new ConcurrentHashMap<>();

    public ChatService(
            ConversationService conversations,
            MessageRepository messages,
            ModelSettingsResolver resolver,
            ToolRegistry tools,
            PermissionPolicy permissionPolicy,
            ToolApprovalService approvals,
            ToolAuditRepository audit,
            KnowledgeRetriever knowledgeRetriever,
            KnowledgeSettings knowledgeSettings,
            MemoryExtractionService memoryExtraction,
            MemoryProfileService memoryProfile,
            PlanService planService,
            PlanApprovalService planApprovals,
            PlanRepository planRepository,
            ImageStore imageStore,
            MessageImageRepository messageImages) {
        this.conversations = conversations;
        this.messages = messages;
        this.resolver = resolver;
        this.tools = tools;
        this.permissionPolicy = permissionPolicy;
        this.approvals = approvals;
        this.audit = audit;
        this.knowledgeRetriever = knowledgeRetriever;
        this.knowledgeSettings = knowledgeSettings;
        this.memoryExtraction = memoryExtraction;
        this.memoryProfile = memoryProfile;
        this.planService = planService;
        this.planApprovals = planApprovals;
        this.planRepository = planRepository;
        this.imageStore = imageStore;
        this.messageImages = messageImages;
    }

    /**
     * 开始一次流式回答。
     *
     * @param conversationId 会话 id
     * @param content 用户消息
     * @param planMode 是否先出计划、等用户确认后再分步执行
     * @return SSE 连接
     */
    public SseEmitter stream(
            String conversationId,
            String content,
            boolean planMode,
            List<ImageStore.Upload> images) {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("消息不能为空");
        }
        String userId = UserContext.require();
        List<ImageStore.Stored> storedImages = imageStore.saveAll(images);
        conversations.get(conversationId);
        var userMessage = conversations.appendUserMessage(conversationId, content);
        for (int index = 0; index < storedImages.size(); index++) {
            ImageStore.Stored image = storedImages.get(index);
            messageImages.save(
                    userMessage.id(),
                    index + 1,
                    image.mimeType(),
                    image.fileName(),
                    image.sizeBytes());
        }

        SseEmitter emitter = new SseEmitter(0L);
        ChatRun run = new ChatRun(conversationId, emitter, content, planMode, storedImages, userId);
        runs.put(conversationId, run);
        emitter.onCompletion(() -> runs.remove(conversationId, run));
        emitter.onTimeout(() -> {
            run.cancel();
            runs.remove(conversationId, run);
        });
        Thread.ofVirtual()
                .name("chat-" + conversationId)
                .start(() -> UserContext.runAs(userId, () -> run(run)));
        return emitter;
    }

    /** 停止某个会话正在进行的回答。 */
    public boolean stop(String conversationId) {
        ChatRun run = runs.get(conversationId);
        if (run == null) {
            return false;
        }
        run.cancel();
        approvals.cancelAll(conversationId);
        planApprovals.cancelAll(conversationId);
        return true;
    }

    /** 是否正在生成。 */
    public boolean isRunning(String conversationId) {
        return runs.containsKey(conversationId);
    }

    private void run(ChatRun run) {
        StringBuilder content = new StringBuilder();
        StringBuilder thinking = new StringBuilder();
        String status = "complete";
        try {
            ModelSettings settings = resolver.settings();
            StreamingChatModel model = resolver.provider().streamingChatModel(settings);
            List<io.github.beforeg.a1ex.core.chat.ChatMessage> history =
                    messages.listByConversation(run.conversationId);
            List<ChatMessage> context =
                    new ArrayList<>(toLangChain4j(assembleContext(settings, history)));
            injectMemory(run, context);
            injectKnowledge(run, context);
            injectImages(run, context);

            Throwable failure;
            if (run.planMode) {
                failure = executePlan(run, model, context, content, thinking);
            } else {
                failure = executeLoop(run, model, context, content, thinking);
            }

            boolean cancelled = run.cancelled();
            status = cancelled || failure != null ? "partial" : "complete";
            var saved =
                    messages.append(
                            run.conversationId,
                            MessageRole.ASSISTANT,
                            content.toString(),
                            thinking.isEmpty() ? null : thinking.toString(),
                            null,
                            status);
            if (failure != null) {
                send(run, "error", Map.of("message", describe(failure), "retryable", false));
            }
            send(
                    run,
                    "done",
                    Map.of("messageId", saved.id(), "status", status, "cancelled", cancelled));
            if ("complete".equals(status) && !content.isEmpty()) {
                // 回答已经发完，再异步提炼长期记忆，失败不影响对话
                memoryExtraction.extractAsync(run.userId, run.userContent, content.toString());
            }
        } catch (RuntimeException e) {
            log.warn("对话中断：{}", e.getMessage());
            if (!content.isEmpty() || !thinking.isEmpty()) {
                messages.append(
                        run.conversationId,
                        MessageRole.ASSISTANT,
                        content.toString(),
                        thinking.isEmpty() ? null : thinking.toString(),
                        null,
                        "partial");
            }
            send(run, "error", Map.of("message", describe(e), "retryable", false));
        } finally {
            run.finish();
            runs.remove(run.conversationId, run);
        }
    }

    /**
     * 把这一轮上传的图片放进当前用户消息里（只带当前消息的图片，历史图片只在界面展示）。
     *
     * <p>当前模型不支持图片时直接报错，不发给模型。
     */
    private void injectImages(ChatRun run, List<ChatMessage> context) {
        if (run.images.isEmpty()) {
            return;
        }
        if (!resolver.capabilities().images()) {
            throw new IllegalArgumentException("当前模型不支持图片输入，请换一个支持图片的模型");
        }
        List<Content> contents = new ArrayList<>();
        contents.add(TextContent.from(run.userContent));
        for (ImageStore.Stored image : run.images) {
            contents.add(
                    new ImageContent(imageStore.readBase64(image.fileName()), image.mimeType()));
        }
        UserMessage withImages = UserMessage.from(contents);
        int last = context.size() - 1;
        if (last >= 0 && context.get(last) instanceof UserMessage) {
            context.set(last, withImages);
        } else {
            context.add(withImages);
        }
    }

    /** 普通对话：模型 → 工具 → 再问一轮，直到模型不再要工具或到达步数上限。 */
    private Throwable executeLoop(
            ChatRun run,
            StreamingChatModel model,
            List<ChatMessage> context,
            StringBuilder content,
            StringBuilder thinking) {
        for (int step = 1; step <= MAX_STEPS; step++) {
            TurnResult turn = streamTurn(run, model, context);
            if (turn.error() != null) {
                return turn.error();
            }
            content.append(turn.content());
            thinking.append(turn.thinking());
            context.add(
                    AiMessage.builder()
                            .text(turn.content())
                            .thinking(turn.thinking())
                            .toolExecutionRequests(turn.toolRequests())
                            .build());
            if (turn.toolRequests().isEmpty()) {
                return null;
            }
            if (step == MAX_STEPS) {
                return new IllegalStateException("达到步数上限（" + MAX_STEPS + " 步），已停止");
            }
            for (ToolExecutionRequest request : turn.toolRequests()) {
                ToolExecutionResultMessage result = executeTool(run, request);
                context.add(result);
            }
            if (run.cancelled()) {
                return null;
            }
        }
        return null;
    }

    /**
     * 计划模式：先让模型出结构化计划，等用户确认后按步骤执行。
     *
     * <p>计划与每一步的状态都落库，所以重启后可以只续跑没执行完的步骤。
     */
    private Throwable executePlan(
            ChatRun run,
            StreamingChatModel model,
            List<ChatMessage> baseContext,
            StringBuilder content,
            StringBuilder thinking) {
        Plan plan;
        try {
            plan = planService.generate(run.userContent);
        } catch (PlanException e) {
            return e;
        }
        String planId = planRepository.savePending(run.conversationId, plan.goal(), plan.steps());
        PlanApprovalService.Request approval = planApprovals.request(run.conversationId, plan);
        Map<String, Object> planEvent = new LinkedHashMap<>();
        planEvent.put("requestId", approval.requestId());
        planEvent.put("planId", planId);
        planEvent.put("goal", plan.goal());
        planEvent.put("steps", plan.steps());
        send(run, "plan_required", planEvent);
        if (!planApprovals.await(approval) || run.cancelled()) {
            planRepository.updateStatus(planId, PlanStatus.CANCELLED);
            send(run, "plan_rejected", Map.of());
            content.append("已取消计划。");
            return null;
        }

        planRepository.updateStatus(planId, PlanStatus.RUNNING);
        StoredPlan stored = planRepository.find(planId).orElseThrow();
        List<ChatMessage> context = new ArrayList<>(baseContext);
        context.add(SystemMessage.from(planSystemPrompt(stored)));
        return executeStoredSteps(run, model, stored, context, content, thinking);
    }

    /** 按顺序执行计划里所有待执行（pending）的步骤；已完成的步骤绝不重跑。 */
    private Throwable executeStoredSteps(
            ChatRun run,
            StreamingChatModel model,
            StoredPlan plan,
            List<ChatMessage> context,
            StringBuilder content,
            StringBuilder thinking) {
        long totalSteps = plan.steps().size();
        long doneSteps =
                plan.steps().stream().filter(step -> step.status() == StepStatus.DONE).count();
        for (StoredStep step : plan.steps()) {
            if (step.status() != StepStatus.PENDING) {
                continue;
            }
            if (run.cancelled()) {
                planRepository.updateStatus(plan.id(), PlanStatus.CANCELLED);
                return null;
            }
            if (run.planBudgetExceeded()) {
                planRepository.updateStatus(plan.id(), PlanStatus.FAILED);
                return new IllegalStateException(run.budgetMessage());
            }
            send(run, "plan_step", stepEvent(step.ordinal(), step.title(), "running"));
            planRepository.startStep(step.id());
            StringBuilder stepContent = new StringBuilder();
            StringBuilder stepThinking = new StringBuilder();
            List<ChatMessage> stepContext = new ArrayList<>(context);
            stepContext.add(UserMessage.from("现在执行第 " + step.ordinal() + " 步：" + step.title()));
            Throwable failure = executeLoop(run, model, stepContext, stepContent, stepThinking);
            if (failure != null) {
                planRepository.failStep(step.id(), describe(failure));
                planRepository.updateStatus(plan.id(), PlanStatus.FAILED);
                send(run, "plan_step", stepEvent(step.ordinal(), step.title(), "failed"));
                return failure;
            }
            planRepository.finishStep(step.id(), stepContent.toString());
            send(run, "plan_step", stepEvent(step.ordinal(), step.title(), "done"));
            doneSteps++;
            send(
                    run,
                    "plan_progress",
                    Map.of(
                            "done", doneSteps,
                            "total", totalSteps,
                            "tokens", run.estimatedTokens()));
            content.append("\n\n**第 ")
                    .append(step.ordinal())
                    .append(" 步：")
                    .append(step.title())
                    .append("**\n\n")
                    .append(stepContent);
            thinking.append(stepThinking);
            context.add(AiMessage.builder().text(stepContent.toString()).build());
        }
        planRepository.updateStatus(plan.id(), PlanStatus.DONE);
        return null;
    }

    /**
     * 继续执行一份被中断的计划（只跑 pending 步骤），走和聊天一样的 SSE 流程。
     *
     * @param conversationId 会话
     * @param planId 计划 id
     * @return SSE 连接
     */
    public SseEmitter resumePlan(String conversationId, String planId) {
        conversations.get(conversationId);
        StoredPlan plan =
                planRepository
                        .find(planId)
                        .orElseThrow(() -> new IllegalArgumentException("计划不存在：" + planId));
        if (!plan.conversationId().equals(conversationId)) {
            throw new IllegalArgumentException("这个计划不属于该会话");
        }
        if (!plan.hasPendingSteps()) {
            throw new IllegalArgumentException("这份计划没有待执行的步骤");
        }
        planRepository.updateStatus(planId, PlanStatus.RUNNING);
        String userId = UserContext.require();
        SseEmitter emitter = new SseEmitter(0L);
        ChatRun run = new ChatRun(conversationId, emitter, plan.goal(), true, List.of(), userId);
        runs.put(conversationId, run);
        emitter.onCompletion(() -> runs.remove(conversationId, run));
        emitter.onTimeout(() -> {
            run.cancel();
            runs.remove(conversationId, run);
        });
        Thread.ofVirtual()
                .name("plan-resume-" + planId)
                .start(() -> UserContext.runAs(userId, () -> resume(run, plan)));
        return emitter;
    }

    private void resume(ChatRun run, StoredPlan plan) {
        StringBuilder content = new StringBuilder();
        StringBuilder thinking = new StringBuilder();
        String status = "complete";
        try {
            ModelSettings settings = resolver.settings();
            StreamingChatModel model = resolver.provider().streamingChatModel(settings);
            List<io.github.beforeg.a1ex.core.chat.ChatMessage> history =
                    messages.listByConversation(run.conversationId);
            List<ChatMessage> context =
                    new ArrayList<>(toLangChain4j(assembleContext(settings, history)));
            injectMemory(run, context);
            injectKnowledge(run, context);
            injectImages(run, context);
            context.add(SystemMessage.from(planSystemPrompt(plan)));

            Throwable failure = executeStoredSteps(run, model, plan, context, content, thinking);
            status = run.cancelled() || failure != null ? "partial" : "complete";
            var saved =
                    messages.append(
                            run.conversationId,
                            MessageRole.ASSISTANT,
                            content.toString(),
                            thinking.isEmpty() ? null : thinking.toString(),
                            null,
                            status);
            if (failure != null) {
                send(run, "error", Map.of("message", describe(failure), "retryable", false));
            }
            send(
                    run,
                    "done",
                    Map.of(
                            "messageId",
                            saved.id(),
                            "status",
                            status,
                            "cancelled",
                            run.cancelled()));
        } catch (RuntimeException e) {
            log.warn("计划续跑中断：{}", e.getMessage());
            send(run, "error", Map.of("message", describe(e), "retryable", false));
        } finally {
            run.finish();
            runs.remove(run.conversationId, run);
        }
    }

    private static Map<String, Object> stepEvent(int index, String title, String status) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("index", index);
        event.put("title", title);
        event.put("status", status);
        return event;
    }

    private static String planSystemPrompt(StoredPlan plan) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("用户已确认以下计划，请按顺序执行。当前只执行我被要求的那一步，不要跳到其它步骤。\n目标：")
                .append(plan.goal())
                .append('\n');
        for (StoredStep step : plan.steps()) {
            prompt.append(step.ordinal()).append(". ").append(step.title()).append('\n');
        }
        return prompt.toString().strip();
    }

    private List<io.github.beforeg.a1ex.core.chat.ChatMessage> assembleContext(
            ModelSettings settings, List<io.github.beforeg.a1ex.core.chat.ChatMessage> history) {
        int contextBudget =
                Math.max(500, (int) (resolver.capabilities().contextWindowTokens() * 0.75));
        HistorySummarizer summarizer =
                history.size() > SUMMARY_THRESHOLD
                        ? new ModelHistorySummarizer(resolver.provider().chatModel(settings))
                        : null;
        return new ContextAssembler(contextBudget).assemble(history, summarizer);
    }

    /**
     * 把已确认的长期记忆拼成画像提示，插在系统提示后面。
     *
     * <p>每次回答现算：用户刚确认/删除的记忆立刻生效，不需要重启或新开会话。
     */
    private void injectMemory(ChatRun run, List<ChatMessage> context) {
        memoryProfile
                .blockFor(run.userContent)
                .ifPresent(block -> {
                    int position = 0;
                    while (position < context.size()
                            && context.get(position) instanceof SystemMessage) {
                        position++;
                    }
                    context.add(position, SystemMessage.from(block));
                });
    }

    /**
     * 用最新一条用户消息检索知识库，把资料插到系统提示后面，并把来源发给前端。
     *
     * <p>总开关关掉时完全不检索、不发事件；开着但没找到资料时发一个空的 {@code sources} 事件， 让界面如实告诉用户「知识库中没有找到相关内容」。
     * 检索失败不影响对话：记一条警告，当作没有资料继续回答。
     */
    private void injectKnowledge(ChatRun run, List<ChatMessage> context) {
        if (!knowledgeSettings.isEnabled()) {
            return;
        }
        List<KnowledgeRetriever.Snippet> snippets;
        try {
            snippets = knowledgeRetriever.retrieve(run.userContent);
        } catch (RuntimeException e) {
            log.warn("知识库检索失败，本次回答不注入资料：{}", e.getMessage());
            return;
        }
        if (snippets.isEmpty()) {
            send(run, "sources", Map.of("snippets", List.of()));
            return;
        }
        int position = 0;
        while (position < context.size() && context.get(position) instanceof SystemMessage) {
            position++;
        }
        context.add(position, SystemMessage.from(knowledgeRetriever.systemPrompt(snippets)));
        send(run, "sources", Map.of("snippets", KnowledgeRetriever.sourcesPayload(snippets)));
    }

    /** 一轮模型调用，内部处理限流重试。 */
    private TurnResult streamTurn(
            ChatRun run, StreamingChatModel model, List<ChatMessage> context) {
        run.addModelCall();
        if (run.planBudgetExceeded()) {
            return TurnResult.failure(new IllegalStateException(run.budgetMessage()));
        }
        StringBuilder content = new StringBuilder();
        StringBuilder thinking = new StringBuilder();
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            content.setLength(0);
            thinking.setLength(0);
            AtomicBoolean produced = new AtomicBoolean(false);
            AtomicReference<ChatResponse> response = new AtomicReference<>();
            AtomicReference<Throwable> error = new AtomicReference<>();
            CountDownLatch finished = new CountDownLatch(1);

            ChatRequest.Builder builder = ChatRequest.builder().messages(List.copyOf(context));
            if (!tools.isEmpty()) {
                builder.toolSpecifications(tools.specifications());
            }
            try {
                model.chat(
                        builder.build(),
                        new StreamingChatResponseHandler() {
                            @Override
                            public void onPartialThinking(PartialThinking partialThinking) {
                                if (run.cancelled()) {
                                    return;
                                }
                                thinking.append(partialThinking.text());
                                send(run, "thinking", Map.of("text", partialThinking.text()));
                            }

                            @Override
                            public void onPartialResponse(String partialResponse) {
                                if (run.cancelled()) {
                                    return;
                                }
                                produced.set(true);
                                content.append(partialResponse);
                                send(run, "token", Map.of("text", partialResponse));
                            }

                            @Override
                            public void onCompleteResponse(ChatResponse completeResponse) {
                                response.set(completeResponse);
                                finished.countDown();
                            }

                            @Override
                            public void onError(Throwable throwable) {
                                error.set(throwable);
                                finished.countDown();
                            }
                        });
            } catch (RuntimeException syncError) {
                error.set(syncError);
                finished.countDown();
            }

            boolean completed;
            try {
                completed = finished.await(RESPONSE_TIMEOUT_MINUTES, TimeUnit.MINUTES);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return TurnResult.failure(new IllegalStateException("对话被中断"));
            }
            if (!completed) {
                return TurnResult.failure(new IllegalStateException("模型长时间没有响应"));
            }
            Throwable thrown = error.get();
            if (thrown == null) {
                List<ToolExecutionRequest> toolRequests =
                        response.get() == null
                                ? List.of()
                                : response.get().aiMessage().toolExecutionRequests();
                run.addTokens(
                        estimatePromptTokens(context)
                                + estimateTextTokens(content.toString())
                                + estimateTextTokens(thinking.toString()));
                return new TurnResult(content.toString(), thinking.toString(), toolRequests, null);
            }
            if (run.cancelled()
                    || produced.get()
                    || !isRetryable(thrown)
                    || attempt == MAX_ATTEMPTS) {
                return TurnResult.failure(thrown);
            }
            long backoffMillis = 500L * attempt;
            log.warn("模型调用失败，{} 毫秒后重试（第 {} 次）：{}", backoffMillis, attempt, thrown.getMessage());
            try {
                Thread.sleep(backoffMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return TurnResult.failure(new IllegalStateException("对话被中断"));
            }
        }
        return TurnResult.failure(new IllegalStateException("模型调用失败"));
    }

    /** 预览失败不影响确认流程，退化成只显示参数。 */
    private static Optional<ToolPreview> previewOf(A1exTool tool, Map<String, Object> arguments) {
        try {
            return tool.preview(arguments);
        } catch (RuntimeException e) {
            log.debug("工具 {} 预览失败：{}", tool.name(), e.getMessage());
            return Optional.empty();
        }
    }

    /** 执行一个工具调用，返回要放回上下文的结果消息。 */
    private ToolExecutionResultMessage executeTool(ChatRun run, ToolExecutionRequest request) {
        send(
                run,
                "tool_request",
                Map.of(
                        "id",
                        request.id(),
                        "name",
                        request.name(),
                        "arguments",
                        request.arguments()));
        A1exTool tool = tools.find(request.name()).orElse(null);
        if (tool == null) {
            String message = "没有这个工具：" + request.name();
            send(
                    run,
                    "tool_result",
                    Map.of(
                            "id",
                            request.id(),
                            "name",
                            request.name(),
                            "content",
                            message,
                            "error",
                            true));
            return ToolExecutionResultMessage.from(request, message);
        }
        Map<String, Object> arguments = parseArguments(request.arguments());
        ToolGate.GateDecision decision = permissionPolicy.decide(tool);
        if (!decision.allowed()) {
            audit.record(run.conversationId, request.name(), request.arguments(), "rejected", null);
            String message = "工具调用被拒绝：" + decision.reason();
            send(
                    run,
                    "tool_result",
                    Map.of(
                            "id",
                            request.id(),
                            "name",
                            request.name(),
                            "content",
                            message,
                            "error",
                            true));
            return ToolExecutionResultMessage.from(request, message);
        }
        if (decision.needsConfirmation()) {
            var approval =
                    approvals.request(run.conversationId, request.name(), request.arguments());
            audit.record(run.conversationId, request.name(), request.arguments(), "pending", null);
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("requestId", approval.requestId());
            event.put("tool", request.name());
            event.put("arguments", request.arguments());
            event.put("risk", tool.risk().name());
            previewOf(tool, arguments).ifPresent(preview -> event.put("preview", preview));
            send(run, "approval_required", event);
            boolean approved = approvals.await(approval);
            if (!approved) {
                audit.record(
                        run.conversationId, request.name(), request.arguments(), "rejected", null);
                String message = "用户拒绝了这次工具调用：" + request.name();
                send(
                        run,
                        "tool_result",
                        Map.of(
                                "id",
                                request.id(),
                                "name",
                                request.name(),
                                "content",
                                message,
                                "error",
                                true));
                return ToolExecutionResultMessage.from(request, message);
            }
            audit.record(run.conversationId, request.name(), request.arguments(), "allowed", null);
        }
        String result;
        boolean error = false;
        try {
            result = tool.execute(arguments);
        } catch (io.github.beforeg.a1ex.core.tool.ToolException e) {
            result = "工具执行失败：" + e.getMessage();
            error = true;
        } catch (RuntimeException e) {
            log.warn("工具 {} 执行异常：{}", tool.name(), e.getMessage());
            result = "工具执行异常：" + e.getMessage();
            error = true;
        }
        audit.record(run.conversationId, request.name(), request.arguments(), "allowed", result);
        send(
                run,
                "tool_result",
                Map.of(
                        "id",
                        request.id(),
                        "name",
                        request.name(),
                        "content",
                        result,
                        "error",
                        error));
        return ToolExecutionResultMessage.from(request, result);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseArguments(String arguments) {
        if (arguments == null || arguments.isBlank()) {
            return Map.of();
        }
        try {
            return MAPPER.readValue(arguments, Map.class);
        } catch (IOException e) {
            return Map.of();
        }
    }

    private static List<ChatMessage> toLangChain4j(
            List<io.github.beforeg.a1ex.core.chat.ChatMessage> history) {
        List<ChatMessage> messages = new ArrayList<>();
        for (var message : history) {
            switch (message.role()) {
                case USER -> messages.add(UserMessage.from(message.content()));
                case SYSTEM -> messages.add(SystemMessage.from(message.content()));
                case ASSISTANT ->
                        messages.add(
                                AiMessage.builder()
                                        .text(message.content())
                                        .thinking(
                                                message.thinking() == null
                                                        ? ""
                                                        : message.thinking())
                                        .build());
                case TOOL -> messages.add(UserMessage.from("[工具结果] " + message.content()));
            }
        }
        return messages;
    }

    private static boolean isRetryable(Throwable error) {
        // LangChain4j 把常见 HTTP 错误映射成专门的异常（429 → RateLimitException，5xx →
        // InternalServerException），这些异常的消息里只有响应体、没有状态码，所以按类型判断
        if (error instanceof dev.langchain4j.exception.RateLimitException
                || error instanceof dev.langchain4j.exception.InternalServerException) {
            return true;
        }
        if (error instanceof dev.langchain4j.exception.HttpException httpException) {
            int status = httpException.statusCode();
            return status == 429
                    || status == 500
                    || status == 502
                    || status == 503
                    || status == 504;
        }
        String message = error.getMessage() == null ? "" : error.getMessage();
        return message.contains("429")
                || message.contains("500")
                || message.contains("502")
                || message.contains("503")
                || message.contains("504");
    }

    private static String describe(Throwable error) {
        String message =
                error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        return message.length() <= 300 ? message : message.substring(0, 300) + "…";
    }

    /** 粗估一段文本的 token 数：按「字符数 / 2」估算，只用于计划模式的上限保护。 */
    private static long estimateTextTokens(String text) {
        return text == null || text.isEmpty() ? 0 : Math.max(1, text.length() / 2);
    }

    /** 粗估一轮提示的 token 数（同样按字符数 / 2）。 */
    private static long estimatePromptTokens(List<ChatMessage> messages) {
        long chars = 0;
        for (ChatMessage message : messages) {
            chars += message.toString().length();
        }
        return Math.max(1, chars / 2);
    }

    private static void send(ChatRun run, String event, Map<String, Object> data) {
        try {
            run.emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            run.cancel();
        }
    }

    /** 一轮模型调用的结果。 */
    private record TurnResult(
            String content,
            String thinking,
            List<ToolExecutionRequest> toolRequests,
            Throwable error) {

        static TurnResult failure(Throwable error) {
            return new TurnResult("", "", List.of(), error);
        }
    }

    /** 一次正在进行的回答。 */
    private static final class ChatRun {
        private final String conversationId;
        private final String userContent;
        private final boolean planMode;
        private final List<ImageStore.Stored> images;
        private final String userId;
        private final SseEmitter emitter;
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final CompletableFuture<Void> finished = new CompletableFuture<>();
        private final AtomicInteger modelCalls = new AtomicInteger();
        private final AtomicLong estimatedTokens = new AtomicLong();

        private ChatRun(
                String conversationId,
                SseEmitter emitter,
                String userContent,
                boolean planMode,
                List<ImageStore.Stored> images,
                String userId) {
            this.conversationId = conversationId;
            this.emitter = emitter;
            this.userContent = userContent;
            this.planMode = planMode;
            this.images = images == null ? List.of() : List.copyOf(images);
            this.userId = userId;
        }

        void addModelCall() {
            modelCalls.incrementAndGet();
        }

        void addTokens(long tokens) {
            estimatedTokens.addAndGet(Math.max(0, tokens));
        }

        long estimatedTokens() {
            return estimatedTokens.get();
        }

        /** 计划模式超出上限（步数或估算 token）时返回 true。普通对话不设这个上限。 */
        boolean planBudgetExceeded() {
            return planMode
                    && (modelCalls.get() > MAX_PLAN_MODEL_CALLS
                            || estimatedTokens.get() > MAX_PLAN_TOKENS);
        }

        String budgetMessage() {
            String reason =
                    estimatedTokens.get() > MAX_PLAN_TOKENS
                            ? "本次计划估算已用 " + estimatedTokens.get() + " token，超过上限 " + MAX_PLAN_TOKENS
                            : "本次计划的模型调用次数超过上限 " + MAX_PLAN_MODEL_CALLS;
            return reason + "，已停止";
        }

        boolean cancelled() {
            return cancelled.get();
        }

        void cancel() {
            cancelled.set(true);
        }

        void finish() {
            try {
                emitter.complete();
            } catch (RuntimeException ignored) {
                // 已经完成或断连
            } finally {
                finished.complete(null);
            }
        }
    }
}
