package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.chat.ChatService;
import io.github.beforeg.a1ex.infra.plan.PlanRepository;
import io.github.beforeg.a1ex.infra.plan.StoredPlan;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 计划查询与续跑：会话里有哪些计划、哪些被中断了可以继续执行。 */
@RestController
@RequestMapping("/api/conversations/{id}/plans")
public class PlanController {

    private final PlanRepository plans;
    private final ChatService chatService;

    public PlanController(PlanRepository plans, ChatService chatService) {
        this.plans = plans;
        this.chatService = chatService;
    }

    /** 某个会话的全部计划（旧的在前面），前端用来发现被中断的计划。 */
    @GetMapping
    public List<PlanView> list(@PathVariable String id) {
        return plans.listByConversation(id).stream().map(PlanController::view).toList();
    }

    /** 继续执行被中断的计划：只跑没执行完的步骤，流式返回进度。 */
    @PostMapping(value = "/{planId}/resume", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter resume(@PathVariable String id, @PathVariable String planId) {
        return chatService.resumePlan(id, planId);
    }

    private static PlanView view(StoredPlan plan) {
        return new PlanView(
                plan.id(),
                plan.goal(),
                plan.status().code(),
                plan.hasPendingSteps(),
                plan.createdAt().toString(),
                plan.steps().stream()
                        .map(step ->
                                new StepView(
                                        step.id(),
                                        step.ordinal(),
                                        step.title(),
                                        step.status().code(),
                                        step.result()))
                        .toList());
    }

    /**
     * 计划摘要。
     *
     * @param id 计划 id
     * @param goal 目标
     * @param status 计划状态
     * @param resumable 是否还有没执行的步骤
     * @param createdAt 创建时间
     * @param steps 步骤
     */
    public record PlanView(
            String id,
            String goal,
            String status,
            boolean resumable,
            String createdAt,
            List<StepView> steps) {}

    /**
     * 步骤摘要。
     *
     * @param id 步骤 id
     * @param ordinal 序号
     * @param title 标题
     * @param status 状态
     * @param result 结果
     */
    public record StepView(String id, int ordinal, String title, String status, String result) {}
}
