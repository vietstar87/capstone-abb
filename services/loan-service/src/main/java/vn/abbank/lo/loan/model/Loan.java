package vn.abbank.lo.loan.model;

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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;
import vn.abbank.lo.loan.repository.LoanRepository;

/** Loan row. Status is only ever changed by {@link LoanRepository#transition}, never by dirty checking. */
@Entity
@Table(name = "loan")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Loan implements Persistable<UUID> {

  @Id private UUID id;
  @Column(name = "customer_id", nullable = false, updatable = false) private UUID customerId;
  @Column(nullable = false, updatable = false) private long amount;
  @Column(name = "term_months", nullable = false, updatable = false) private int termMonths;
  @Column(nullable = false, updatable = false) private String purpose;
  @Column(name = "declared_monthly_income", nullable = false, updatable = false) private long declaredMonthlyIncome;
  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(nullable = false, updatable = false, length = 3) private String currency;
  @Column(nullable = false, updatable = false) private String status;
  @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
  @Column(name = "updated_at", nullable = false, updatable = false) private Instant updatedAt;
  @Column(name = "closed_at", updatable = false) private Instant closedAt;

  @Transient private boolean isNew;

  public static Loan pending(UUID id, UUID customerId, long amount, int termMonths, String purpose,
                             long declaredMonthlyIncome, String currency, Instant now) {
    Loan l = new Loan();
    l.id = id;
    l.customerId = customerId;
    l.amount = amount;
    l.termMonths = termMonths;
    l.purpose = purpose;
    l.declaredMonthlyIncome = declaredMonthlyIncome;
    l.currency = currency;
    l.status = LoanStatus.PENDING.name();
    l.createdAt = now;
    l.updatedAt = now;
    l.isNew = true;
    return l;
  }

  @Override public UUID getId() { return id; }
  @Override public boolean isNew() { return isNew; }

  @PostPersist @PostLoad void markNotNew() { isNew = false; }

  public UUID customerId() { return customerId; }
  public long amount() { return amount; }
  public int termMonths() { return termMonths; }
  public String purpose() { return purpose; }
  public long declaredMonthlyIncome() { return declaredMonthlyIncome; }
  public String currency() { return currency; }
  public LoanStatus status() { return LoanStatus.valueOf(status); }
  public Instant createdAt() { return createdAt; }
  public Instant updatedAt() { return updatedAt; }
  public Instant closedAt() { return closedAt; }
}
