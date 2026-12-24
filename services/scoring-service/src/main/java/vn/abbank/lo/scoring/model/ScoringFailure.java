package vn.abbank.lo.scoring.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/** Rows are inserted through the repository's native ON CONFLICT DO NOTHING; {@code failed_at} defaults to now(). */
@Entity
@Immutable
@Table(name = "scoring_failure")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ScoringFailure {

  @Id
  @Column(name = "loan_id")
  private UUID loanId;

  @Column(nullable = false, updatable = false, length = 500)
  private String reason;

  @Column(name = "failed_at", insertable = false, updatable = false)
  private Instant failedAt;

}
