package vn.abbank.lo.approval.repository;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.abbank.lo.approval.model.ApprovalDecision;
import vn.abbank.lo.approval.model.Decision;

public interface ApprovalDecisionRepository extends JpaRepository<ApprovalDecision, UUID> {

  /** The internal note is deliberately not selected: it never leaves the service (BR-09). */
  @Query("select new vn.abbank.lo.approval.model.Decision(d.loanId, d.outcome, d.rejectReasonCode, d.decidedBy, d.decidedAt) "
      + "from ApprovalDecision d where d.loanId = :id")
  Optional<Decision> findDecision(@Param("id") UUID loanId);
}
