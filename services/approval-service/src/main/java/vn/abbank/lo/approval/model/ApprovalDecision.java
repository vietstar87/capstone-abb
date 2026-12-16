package vn.abbank.lo.approval.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

/** Row of {@code approval_decision}; immutable (BR-05, enforced by a DB trigger too). The loan id is assigned, never generated. */
@Entity
@Table(name = "approval_decision")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApprovalDecision implements Persistable<UUID> {

  @Id
  @Column(name = "loan_id", nullable = false, updatable = false)
  private UUID loanId;

  @Column(nullable = false, updatable = false, length = 10)
  private String outcome;

  @Column(name = "decided_by", nullable = false, updatable = false)
  private UUID decidedBy;

  @Column(name = "decided_at", nullable = false, updatable = false)
  private Instant decidedAt;

  @Column(name = "reject_reason_code", updatable = false, length = 30)
  private String rejectReasonCode;

  @Column(name = "internal_note", updatable = false, length = 1000)
  private String internalNote;

  @Transient
  private boolean isNew = true;

  public ApprovalDecision(UUID loanId, String outcome, UUID decidedBy, Instant decidedAt, String reasonCode, String note) {
    this.loanId = loanId;
    this.outcome = outcome;
    this.decidedBy = decidedBy;
    this.decidedAt = decidedAt;
    this.rejectReasonCode = reasonCode;
    this.internalNote = note;
  }

  @Override
  public UUID getId() {
    return loanId;
  }

  @Override
  public boolean isNew() {
    return isNew;
  }

  @PostLoad
  @PostPersist
  void markNotNew() {
    this.isNew = false;
  }
}
