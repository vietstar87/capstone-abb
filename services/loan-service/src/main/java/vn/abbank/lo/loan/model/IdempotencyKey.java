package vn.abbank.lo.loan.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

/**
 * (customer, Idempotency-Key) -> request hash and the loan it created. Always inserted, never merged: a duplicate
 * must surface as a unique violation (23505), not silently update an existing row.
 */
@Entity
@Table(name = "idempotency_key")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IdempotencyKey implements Persistable<IdempotencyKey.Id> {

  @Embeddable
  public record Id(@Column(name = "customer_id") UUID customerId, @Column(name = "key") String key)
      implements Serializable {}

  @EmbeddedId private Id id;
  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "request_hash", nullable = false, updatable = false, length = 64) private String requestHash;
  @Column(name = "loan_id", nullable = false, updatable = false) private UUID loanId;
  @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;

  @Transient private boolean isNew;

  public IdempotencyKey(UUID customerId, String key, String requestHash, UUID loanId, Instant createdAt) {
    this.id = new Id(customerId, key);
    this.requestHash = requestHash;
    this.loanId = loanId;
    this.createdAt = createdAt;
    this.isNew = true;
  }

  @Override public Id getId() { return id; }
  @Override public boolean isNew() { return isNew; }

  @PostPersist @PostLoad void markNotNew() { isNew = false; }

  public String requestHash() { return requestHash; }
  public UUID loanId() { return loanId; }
}
