package vn.abbank.lo.scoring.repository;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.abbank.lo.scoring.model.ScoringFailure;

public interface ScoringFailureRepository extends JpaRepository<ScoringFailure, UUID> {

  /** ON CONFLICT DO NOTHING keeps the dead-letter hook idempotent. @return 1 when this call created the row. */
  @Modifying
  @Query(nativeQuery = true, value = """
      INSERT INTO scoring_failure (loan_id, reason) VALUES (:loanId, :reason)
      ON CONFLICT (loan_id) DO NOTHING
      """)
  int insertIfAbsent(@Param("loanId") UUID loanId, @Param("reason") String reason);
}
