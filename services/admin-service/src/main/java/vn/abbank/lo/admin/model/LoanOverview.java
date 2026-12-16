package vn.abbank.lo.admin.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Admin read model row ({@code loan_overview}): one per loan, built only from consumed events. */
@Entity
@Table(name = "loan_overview")
public class LoanOverview {

  @Id
  @Column(name = "loan_id")
  private UUID loanId;

  @Column(name = "customer_id")
  private UUID customerId;

  private Long amount;

  @Column(name = "term_months")
  private Integer termMonths;

  @Column(nullable = false)
  private String status;

  private Integer score;

  private String band;

  @Column(name = "decided_by")
  private String decidedBy;

  @Column(name = "failure_claim")
  private String failureClaim;

  @Column(name = "last_event_id")
  private String lastEventId;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  /** Set by the database default. */
  @Column(name = "created_at", insertable = false, updatable = false)
  private Instant createdAt;

  protected LoanOverview() {}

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

  public UUID getLoanId() { return loanId; }

  public UUID getCustomerId() { return customerId; }

  public Long getAmount() { return amount; }

  public Integer getTermMonths() { return termMonths; }

  public String getStatus() { return status; }

  public Integer getScore() { return score; }

  public String getBand() { return band; }

  public String getDecidedBy() { return decidedBy; }

  public String getFailureClaim() { return failureClaim; }

  public Instant getCreatedAt() { return createdAt; }

  public Instant getUpdatedAt() { return updatedAt; }
}
