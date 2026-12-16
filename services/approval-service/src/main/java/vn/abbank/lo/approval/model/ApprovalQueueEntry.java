package vn.abbank.lo.approval.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Row of {@code approval_queue_entry}. Rows are created by native inserts and moved only by conditional UPDATEs. */
@Entity
@Table(name = "approval_queue_entry")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApprovalQueueEntry {

  @Id
  @Column(name = "loan_id", nullable = false, updatable = false)
  private UUID loanId;

  @Column(name = "customer_id", nullable = false, updatable = false)
  private UUID customerId;

  @Column(nullable = false, updatable = false)
  private long amount;

  @Column(name = "term_months", nullable = false, updatable = false)
  private int termMonths;

  @Column(nullable = false, updatable = false, length = 500)
  private String purpose;

  @Column(name = "declared_monthly_income", nullable = false, updatable = false)
  private long declaredMonthlyIncome;

  @Column(nullable = false, updatable = false)
  private int score;

  @Column(nullable = false, updatable = false, length = 20)
  private String band;

  @Column(nullable = false, length = 20)
  private String state;

  @Column(name = "queued_at", nullable = false, updatable = false)
  private Instant queuedAt;

  @Column(name = "trace_id", updatable = false, length = 64)
  private String traceId;

}
