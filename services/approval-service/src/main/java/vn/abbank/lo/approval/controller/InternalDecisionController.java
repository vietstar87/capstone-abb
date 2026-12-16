package vn.abbank.lo.approval.controller;

import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.approval.model.Decision;
import vn.abbank.lo.approval.service.DecisionService;

/** Verification endpoint; callers are limited by {@code lo.security.internal-azp} (e2e-verifier only). */
@RestController
@RequestMapping("/internal/decisions")
public class InternalDecisionController {

  private final DecisionService decisions;

  public InternalDecisionController(DecisionService decisions) {
    this.decisions = decisions;
  }

  @GetMapping("/{loanId}")
  public Decision get(@PathVariable UUID loanId) {
    return decisions.decisionOf(loanId);
  }
}
