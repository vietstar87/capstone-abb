package vn.abbank.lo.admin.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Admin read model row ({@code loan_overview}): one per loan, built only from consumed events. */
@Entity
@Table(name = "loan_overview")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanOverview {

  @Id
  @Column(name = "loan_id")
  @Getter
  private UUID loanId;

  @Column(name = "customer_id")
  @Getter
  private UUID customerId;

  @Getter
  private Long amount;

  @Column(name = "term_months")
  @Getter
  private Integer termMonths;

  @Column(nullable = false)
  @Getter
  private String status;

  @Getter
  private Integer score;

  @Getter
  private String band;

  @Column(name = "decided_by")
  @Getter
  private String decidedBy;

  @Column(name = "failure_claim")
  @Getter
  private String failureClaim;

  @Column(name = "last_event_id")
  private String lastEventId;

  @Column(name = "updated_at", nullable = false)
  @Getter
  private Instant updatedAt;

  /** Set by the database default. */
  @Column(name = "created_at", insertable = false, updatable = false)
  @Getter
  private Instant createdAt;

  /** Fills only the gaps (first value wins, like {@code COALESCE(column, incoming)}); status and claim are replaced. */
  public void absorb(
      String nextStatus, UUID customer, Long amountValue, Integer term, Integer scoreValue, String bandValue,
      String decider, String claim, String eventId, Instant now) {
    this.status = nextStatus;
    this.customerId = customerId != null ? customerId : customer;
    this.amount = amount != null ? amount : amountValue;
    this.termMonths = termMonths != null ? termMonths : term;
    this.score = score != null ? score : scoreValue;
    this.band = band != null ? band : bandValue;
    this.decidedBy = decidedBy != null ? decidedBy : decider;
    this.failureClaim = claim;
    this.lastEventId = eventId;
    this.updatedAt = now;
  }

}
