package vn.abbank.lo.notification.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Row of {@code notification}. Inserted and marked read only through native statements in
 * {@code NotificationRepository} (ON CONFLICT, DB-side {@code now()}), so this entity is a read model.
 */
@Entity
@Table(name = "notification")
public class Notification {

  @Id
  private UUID id;

  @Column(name = "customer_id", nullable = false, insertable = false, updatable = false)
  private UUID customerId;

  @Column(name = "loan_id", nullable = false, insertable = false, updatable = false)
  private UUID loanId;

  @Column(nullable = false, length = 30, insertable = false, updatable = false)
  private String type;

  @Column(nullable = false, length = 1000, insertable = false, updatable = false)
  private String content;

  @Column(nullable = false, insertable = false, updatable = false)
  private boolean simulated;

  @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "read_at", insertable = false, updatable = false)
  private Instant readAt;

  protected Notification() {}

  public UUID getId() { return id; }
  public UUID getCustomerId() { return customerId; }
  public UUID getLoanId() { return loanId; }
  public String getType() { return type; }
  public String getContent() { return content; }
  public boolean isSimulated() { return simulated; }
  public Instant getCreatedAt() { return createdAt; }
  public Instant getReadAt() { return readAt; }
}
