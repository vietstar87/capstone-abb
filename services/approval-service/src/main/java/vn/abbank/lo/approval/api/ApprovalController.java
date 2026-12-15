package vn.abbank.lo.approval.api;

import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.approval.app.Decision;
import vn.abbank.lo.approval.app.DecisionRequest;
import vn.abbank.lo.approval.app.DecisionService;
import vn.abbank.lo.approval.app.QueueEntry;
import vn.abbank.lo.approval.app.QueueService;

@RestController
@RequestMapping("/api/v1/approvals")
public class ApprovalController {

  private final QueueService queue;
  private final DecisionService decisions;

  public ApprovalController(QueueService queue, DecisionService decisions) {
    this.queue = queue;
    this.decisions = decisions;
  }

  @GetMapping("/queue")
  @PreAuthorize("hasRole('OFFICER')")
  public List<QueueEntry> queue() {
    return queue.queue();
  }

  /** Role checks (including the ROLE_CONFLICT code) live in {@link DecisionService}, in the mandated order. */
  @PostMapping("/{loanId}/decision")
  public Decision decide(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID loanId, @RequestBody DecisionRequest request) {
    return decisions.decide(jwt, loanId, request);
  }
}
