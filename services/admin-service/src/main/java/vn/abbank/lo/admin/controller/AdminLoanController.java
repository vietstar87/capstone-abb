package vn.abbank.lo.admin.controller;

import vn.abbank.lo.admin.dto.LoanOverviewView;

import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.admin.repository.LoanOverviewStore;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.common.error.ErrorEnvelope;

/** Read-only view of the Admin's own read model. There is deliberately no endpoint that decides a loan (BR-06). */
@RestController
@RequestMapping("/api/v1/admin/loans")
@PreAuthorize("hasRole('ADMIN')")
public class AdminLoanController {

  private static final Set<String> STATUSES =
      Set.of("PENDING", "SCORING", "WAITING_APPROVAL", "APPROVED", "REJECTED", "CANCELLED", "FAILED");

  private final LoanOverviewStore store;

  public AdminLoanController(LoanOverviewStore store) {
    this.store = store;
  }

  @GetMapping
  public List<LoanOverviewView> list(
      @RequestParam(required = false) String status, @RequestParam(defaultValue = "500") int limit) {
    if (status != null && !STATUSES.contains(status)) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dữ liệu không hợp lệ",
          List.of(new ErrorEnvelope.FieldError("status", "trạng thái không hợp lệ")));
    }
    return store.list(status, Math.max(1, Math.min(limit, 1000)));
  }
}
