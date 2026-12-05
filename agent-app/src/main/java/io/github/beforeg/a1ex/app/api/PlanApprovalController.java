package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.plan.PlanApprovalService;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 计划确认接口：用户看过计划后决定开始执行还是取消。 */
@RestController
@RequestMapping("/api/plan-approvals")
public class PlanApprovalController {

    private final PlanApprovalService approvals;

    public PlanApprovalController(PlanApprovalService approvals) {
        this.approvals = approvals;
    }

    /**
     * 开始执行或取消一份计划。
     *
     * <p>同一个 requestId 只认第一次，重复提交返回 {@code applied=false}。
     */
    @PostMapping("/{requestId}")
    public Map<String, Boolean> decide(
            @PathVariable String requestId, @RequestBody DecisionRequest request) {
        return Map.of("applied", approvals.resolve(requestId, request.approved()));
    }

    /**
     * 确认请求。
     *
     * @param approved 是否开始执行
     */
    public record DecisionRequest(boolean approved) {}
}
