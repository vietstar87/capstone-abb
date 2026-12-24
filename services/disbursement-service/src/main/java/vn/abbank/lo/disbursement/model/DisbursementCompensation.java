package vn.abbank.lo.disbursement.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Row of {@code disbursement_compensation}, written once per loan through {@code DisbursementCompensationRepository}. */
@Entity
@Table(name = "disbursement_compensation")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DisbursementCompensation {

  @Id
  @Column(name = "loan_id")
  private UUID loanId;

  @Column(name = "compensated_at", nullable = false, insertable = false, updatable = false)
  private Instant compensatedAt;

  @Column(nullable = false, length = 500, insertable = false, updatable = false)
  private String reason;

}
