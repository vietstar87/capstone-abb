package vn.abbank.lo.disbursement.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Row of {@code disbursement}. Inserted and transitioned only through native statements in
 * {@code DisbursementRepository} (ON CONFLICT, DB-side {@code now()}), so this entity is a read model.
 */
@Entity
@Table(name = "disbursement")
public class Disbursement {

  @Id
  private UUID id;

  @Column(name = "loan_id", nullable = false, insertable = false, updatable = false)
  private UUID loanId;

  @Column(name = "customer_id", nullable = false, insertable = false, updatable = false)
  private UUID customerId;

  @Column(nullable = false, insertable = false, updatable = false)
  private long amount;

  @Column(nullable = false, length = 20, insertable = false, updatable = false)
  private String status;

  @Column(name = "failure_reason", length = 500, insertable = false, updatable = false)
  private String failureReason;

  @Column(nullable = false, insertable = false, updatable = false)
  private boolean simulated;

  @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
  private Instant updatedAt;

  protected Disbursement() {}

  public UUID getId() { return id; }
  public UUID getLoanId() { return loanId; }
  public UUID getCustomerId() { return customerId; }
  public long getAmount() { return amount; }
  public String getStatus() { return status; }
  public String getFailureReason() { return failureReason; }
  public boolean isSimulated() { return simulated; }
  public Instant getCreatedAt() { return createdAt; }
  public Instant getUpdatedAt() { return updatedAt; }
}
