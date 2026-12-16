package vn.abbank.lo.scoring.service;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.scoring.model.Assessment;
import vn.abbank.lo.scoring.repository.CreditAssessmentRepository;

@Service
public class AssessmentQueryService {

  private final CreditAssessmentRepository repo;

  public AssessmentQueryService(CreditAssessmentRepository repo) {
    this.repo = repo;
  }

  public Assessment assessment(String loanId) {
    UUID id;
    try {
      id = UUID.fromString(loanId);
    } catch (IllegalArgumentException e) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Mã hồ sơ không hợp lệ");
    }
    return repo.findAssessment(id)
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Chưa có đánh giá cho hồ sơ này"));
  }
}
