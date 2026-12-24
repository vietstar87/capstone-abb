package vn.abbank.lo.loan.controller;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.loan.service.LoanStatusService.LoanStatusItem;
import vn.abbank.lo.loan.service.LoanStatusService;

/** Approval -> Loan status check (D-1). Caller allowlist (azp=approval-service-client) is in application.yml. */
@RestController
@RequiredArgsConstructor
public class InternalLoanController {

  public record LoanStatusRequest(List<UUID> loanIds) {}

  private final LoanStatusService statuses;

  @PostMapping("/internal/loans/status")
  public List<LoanStatusItem> statuses(@RequestBody LoanStatusRequest req) {
    return statuses.statuses(req == null ? null : req.loanIds());
  }
}
