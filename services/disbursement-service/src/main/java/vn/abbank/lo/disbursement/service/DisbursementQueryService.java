package vn.abbank.lo.disbursement.service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.disbursement.model.DisbursementView;
import vn.abbank.lo.disbursement.model.Disbursement;
import vn.abbank.lo.disbursement.repository.DisbursementCompensationRepository;
import vn.abbank.lo.disbursement.repository.DisbursementRepository;

/** Reads only. Disbursement is SIMULATED; every view says so. */
@Service
public class DisbursementQueryService {

  public static final String LABEL = "Giải ngân giả lập (SIMULATED), không có chuyển tiền thật";

  private final DisbursementRepository disbursements;
  private final DisbursementCompensationRepository compensations;

  public DisbursementQueryService(
      DisbursementRepository disbursements, DisbursementCompensationRepository compensations) {
    this.disbursements = disbursements;
    this.compensations = compensations;
  }

  /** 404 (not 403) when the loan is not the caller's, so existence is not leaked (BR-08). */
  public DisbursementView forCustomer(UUID loanId, UUID customerId) {
    return find(loanId).filter(v -> v.customerId().equals(customerId)).orElseThrow(DisbursementQueryService::notFound);
  }

  public DisbursementView any(UUID loanId) {
    return find(loanId).orElseThrow(DisbursementQueryService::notFound);
  }

  @Transactional(readOnly = true)
  Optional<DisbursementView> find(UUID loanId) {
    return disbursements.findByLoanId(loanId).map(this::view);
  }

  private DisbursementView view(Disbursement d) {
    Instant compensatedAt = compensations.findById(d.getLoanId()).map(c -> c.getCompensatedAt()).orElse(null);
    return new DisbursementView(d.getId(), d.getLoanId(), d.getCustomerId(), d.getAmount(), d.getStatus(),
        d.getFailureReason(), d.isSimulated(), LABEL, compensatedAt, d.getCreatedAt(), d.getUpdatedAt());
  }

  private static ApiException notFound() {
    return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy bản ghi giải ngân");
  }
}
