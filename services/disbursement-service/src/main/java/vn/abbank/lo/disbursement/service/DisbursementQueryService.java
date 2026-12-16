package vn.abbank.lo.disbursement.service;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.disbursement.model.DisbursementView;
import vn.abbank.lo.disbursement.repository.DisbursementReadRepository;

/** Reads only. Disbursement is SIMULATED; every view says so. */
@Service
public class DisbursementQueryService {

  private final DisbursementReadRepository repo;

  public DisbursementQueryService(DisbursementReadRepository repo) {
    this.repo = repo;
  }

  /** 404 (not 403) when the loan is not the caller's, so existence is not leaked (BR-08). */
  public DisbursementView forCustomer(UUID loanId, UUID customerId) {
    return repo.find(loanId).filter(v -> v.customerId().equals(customerId)).orElseThrow(DisbursementQueryService::notFound);
  }

  public DisbursementView any(UUID loanId) {
    return repo.find(loanId).orElseThrow(DisbursementQueryService::notFound);
  }

  private static ApiException notFound() {
    return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy bản ghi giải ngân");
  }
}
