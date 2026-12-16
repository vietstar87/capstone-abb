package vn.abbank.lo.scoring.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import vn.abbank.lo.scoring.model.Assessment;

@Repository
public class ScoringRepository {

  private final JdbcClient jdbc;

  public ScoringRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public boolean hasFailure(UUID loanId) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM scoring_failure WHERE loan_id = :l)")
        .param("l", loanId).query(Boolean.class).single();
  }

  public boolean hasAssessment(UUID loanId) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM credit_assessment WHERE loan_id = :l)")
        .param("l", loanId).query(Boolean.class).single();
  }

  /** @return true when this call created the assessment (UNIQUE(loan_id) guards redelivery). */
  public boolean insertAssessment(UUID loanId, UUID customerId, int score, String band, int rulesetVersion,
                                  String inputSnapshotJson, Instant assessedAt) {
    return jdbc.sql("""
            INSERT INTO credit_assessment (id, loan_id, customer_id, score, band, ruleset_version, input_snapshot, assessed_at)
            VALUES (:id, :loan, :cust, :score, :band, :ver, CAST(:snap AS jsonb), :at)
            ON CONFLICT (loan_id) DO NOTHING
            """)
        .param("id", UUID.randomUUID()).param("loan", loanId).param("cust", customerId)
        .param("score", score).param("band", band).param("ver", rulesetVersion)
        .param("snap", inputSnapshotJson).param("at", java.sql.Timestamp.from(assessedAt)).update() == 1;
  }

  /** @return true when this call created the failure row. */
  public boolean insertFailure(UUID loanId, String reason) {
    return jdbc.sql("INSERT INTO scoring_failure (loan_id, reason) VALUES (:l, :r) ON CONFLICT (loan_id) DO NOTHING")
        .param("l", loanId).param("r", reason).update() == 1;
  }

  public Optional<Assessment> findAssessment(UUID loanId) {
    return jdbc.sql("SELECT loan_id, customer_id, score, band, ruleset_version, assessed_at FROM credit_assessment WHERE loan_id = :l")
        .param("l", loanId)
        .query((rs, i) -> new Assessment(rs.getObject("loan_id", UUID.class), rs.getObject("customer_id", UUID.class),
            rs.getInt("score"), rs.getString("band"), rs.getInt("ruleset_version"),
            rs.getTimestamp("assessed_at").toInstant(), true))
        .optional();
  }
}
