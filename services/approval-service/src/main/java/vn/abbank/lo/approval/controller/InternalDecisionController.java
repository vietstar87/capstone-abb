package vn.abbank.lo.approval.controller;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.approval.repository.ApprovalStore;
import vn.abbank.lo.approval.model.Decision;
import vn.abbank.lo.common.error.ApiException;

/** Verification endpoint; callers are limited by {@code lo.security.internal-azp} (e2e-verifier only). */
@RestController
@RequestMapping("/internal/decisions")
public class InternalDecisionController {

  private final ApprovalStore store;

  public InternalDecisionController(ApprovalStore store) {
    this.store = store;
  }

  @GetMapping("/{loanId}")
  public Decision get(@PathVariable UUID loanId) {
    return store.decision(loanId).orElseThrow(
        () -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Chưa có quyết định cho hồ sơ này"));
  }
}
