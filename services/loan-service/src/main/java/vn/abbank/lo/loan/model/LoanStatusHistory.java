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

/** Append-only audit row of one loan status change ({@code loan_status_history}). */
@Entity
@Table(name = "loan_status_history")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanStatusHistory {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;
  @Column(name = "loan_id", nullable = false, updatable = false) private UUID loanId;
  @Column(name = "from_status", updatable = false) private String fromStatus;
  @Column(name = "to_status", nullable = false, updatable = false) private String toStatus;
  @Column(nullable = false, updatable = false) private String cause;
  @Column(name = "event_id", updatable = false) private UUID eventId;
  @Column(name = "occurred_at", nullable = false, updatable = false) private Instant occurredAt;

  public LoanStatusHistory(UUID loanId, String fromStatus, String toStatus, String cause, UUID eventId,
                           Instant occurredAt) {
    this.loanId = loanId;
    this.fromStatus = fromStatus;
    this.toStatus = toStatus;
    this.cause = cause;
    this.eventId = eventId;
    this.occurredAt = occurredAt;
  }

  public String fromStatus() { return fromStatus; }
  public String toStatus() { return toStatus; }
  public Instant occurredAt() { return occurredAt; }
}
