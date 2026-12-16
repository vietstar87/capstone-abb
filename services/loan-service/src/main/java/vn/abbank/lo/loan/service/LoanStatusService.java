package vn.abbank.lo.loan.service;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.common.error.ErrorEnvelope.FieldError;
import vn.abbank.lo.loan.repository.LoanRepository;

/** Approval -> Loan status check (D-1). */
@Service
public class LoanStatusService {

  public record LoanStatusItem(UUID loanId, String status) {}

  static final int MAX_IDS = 1000;

  private final LoanRepository loans;

  public LoanStatusService(LoanRepository loans) {
    this.loans = loans;
  }

  /** Unknown ids are simply absent from the answer. */
  public List<LoanStatusItem> statuses(List<UUID> ids) {
    if (ids == null || ids.isEmpty() || ids.size() > MAX_IDS || ids.contains(null)) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dữ liệu không hợp lệ",
          List.of(new FieldError("loanIds", "phải có từ 1 đến " + MAX_IDS + " mã hồ sơ")));
    }
    return loans.findAllById(ids).stream().map(l -> new LoanStatusItem(l.getId(), l.status().name())).toList();
  }
}
