package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.tool.ToolApprovalService;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 工具调用的用户确认接口。 */
@RestController
@RequestMapping("/api/tool-approvals")
public class ToolApprovalController {

    private final ToolApprovalService approvals;

    public ToolApprovalController(ToolApprovalService approvals) {
        this.approvals = approvals;
    }

    /**
     * 允许或拒绝一次工具调用。
     *
     * <p>同一个 requestId 只认第一次：重复提交返回 {@code applied=false}，工具不会被执行两次。
     */
    @PostMapping("/{requestId}")
    public Map<String, Boolean> decide(
            @PathVariable String requestId, @RequestBody DecisionRequest request) {
        boolean applied = approvals.resolve(requestId, request.approved());
        return Map.of("applied", applied);
    }

    /**
     * 确认请求。
     *
     * @param approved 是否允许
     */
    public record DecisionRequest(boolean approved) {}
}
