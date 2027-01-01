package io.a1ex.server.api;

import io.a1ex.common.error.*;
import io.a1ex.common.model.ToolApprovalRequest;
import io.a1ex.storage.repo.ToolApprovalRepository;
import io.a1ex.tools.ApprovalGate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/approvals")
public class ApprovalController {
    private final ToolApprovalRepository approvals;
    private final ApprovalGate gate;

    public ApprovalController(ToolApprovalRepository approvals, ApprovalGate gate) {
        this.approvals = approvals;
        this.gate = gate;
    }

    public record Decision(Boolean approved, boolean rememberForSession, String note) {}

    @GetMapping("/pending")
    Items<ToolApprovalRequest> pending() {
        return new Items<>(approvals.pending());
    }

    @PostMapping("/{id}/decision")
    ToolApprovalRequest decide(@PathVariable String id, @RequestBody Decision decision) {
        if (decision.approved() == null) throw new ValidationException("Expected approval decision");
        if (!gate.resolve(id, new ApprovalGate.ApprovalDecision(decision.approved(),
                decision.rememberForSession(), decision.note()))) {
            throw new ResourceNotFoundException("Pending approval not found");
        }
        return approvals.find(id).orElseThrow();
    }
}
