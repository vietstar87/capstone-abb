package vn.abbank.lo.loan.controller;

import vn.abbank.lo.loan.model.Loan;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.common.error.ErrorEnvelope.FieldError;
import vn.abbank.lo.loan.repository.LoanRepository;

/** Approval -> Loan status check (D-1). Caller allowlist (azp=approval-service-client) is in application.yml. */
@RestController
public class InternalLoanController {

  public record LoanStatusRequest(List<UUID> loanIds) {}

  public record LoanStatusItem(UUID loanId, String status) {}

  private static final int MAX_IDS = 1000;

  private final LoanRepository loans;

  public InternalLoanController(LoanRepository loans) {
    this.loans = loans;
  }

  /** Unknown ids are simply absent from the answer. */
  @PostMapping("/internal/loans/status")
  public List<LoanStatusItem> statuses(@RequestBody LoanStatusRequest req) {
    if (req == null || req.loanIds() == null || req.loanIds().isEmpty() || req.loanIds().size() > MAX_IDS
        || req.loanIds().contains(null)) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dữ liệu không hợp lệ",
          List.of(new FieldError("loanIds", "phải có từ 1 đến " + MAX_IDS + " mã hồ sơ")));
    }
    return loans.findAllById(req.loanIds()).stream()
        .map(l -> new LoanStatusItem(l.getId(), l.status().name())).toList();
  }
}
