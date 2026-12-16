package vn.abbank.lo.loan.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Informational note on the loan timeline (e.g. a Disbursement* event); never a status change. */
@Entity
@Table(name = "loan_timeline_note")
public class LoanTimelineNote {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;
  @Column(name = "loan_id", nullable = false, updatable = false) private UUID loanId;
  @Column(nullable = false, updatable = false) private String kind;
  /** Set by the database default. */
  @Column(name = "occurred_at", insertable = false, updatable = false) private Instant occurredAt;

  protected LoanTimelineNote() {}

  public LoanTimelineNote(UUID loanId, String kind) {
    this.loanId = loanId;
    this.kind = kind;
  }

  public String kind() { return kind; }
  public Instant occurredAt() { return occurredAt; }
}
