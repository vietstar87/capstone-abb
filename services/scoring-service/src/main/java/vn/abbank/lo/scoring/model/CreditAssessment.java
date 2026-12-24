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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Immutable row (DB trigger forbids UPDATE/DELETE); rows are inserted through the repository's native upsert. */
@Entity
@Immutable
@Table(name = "credit_assessment")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CreditAssessment {

  @Id
  private UUID id;

  @Column(name = "loan_id", nullable = false, updatable = false)
  private UUID loanId;

  @Column(name = "customer_id", nullable = false, updatable = false)
  private UUID customerId;

  @Column(nullable = false, updatable = false)
  private int score;

  @Column(nullable = false, updatable = false, length = 20)
  private String band;

  @Column(name = "ruleset_version", nullable = false, updatable = false)
  private int rulesetVersion;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "input_snapshot", nullable = false, updatable = false)
  private String inputSnapshot;

  @Column(name = "assessed_at", nullable = false, updatable = false)
  private Instant assessedAt;

}
