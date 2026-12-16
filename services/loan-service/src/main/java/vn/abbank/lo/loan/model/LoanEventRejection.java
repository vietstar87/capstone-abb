package vn.abbank.lo.loan.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Explicit record of an event that lost a transition (BR-13); never a silent drop. */
@Entity
@Table(name = "loan_event_rejection")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanEventRejection {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;
  @Column(name = "loan_id", nullable = false, updatable = false) private UUID loanId;
  @Column(name = "event_id", updatable = false) private UUID eventId;
  @Column(name = "event_type", nullable = false, updatable = false) private String eventType;
  @Column(nullable = false, updatable = false) private String reason;
  /** Set by the database default. */
  @Column(name = "rejected_at", insertable = false, updatable = false) private Instant rejectedAt;

  public LoanEventRejection(UUID loanId, UUID eventId, String eventType, String reason) {
    this.loanId = loanId;
    this.eventId = eventId;
    this.eventType = eventType;
    this.reason = reason;
  }
}
