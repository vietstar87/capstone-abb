package vn.abbank.lo.scoring.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.abbank.lo.scoring.model.Assessment;
import vn.abbank.lo.scoring.model.CreditAssessment;

public interface CreditAssessmentRepository extends JpaRepository<CreditAssessment, UUID> {

  boolean existsByLoanId(UUID loanId);

  long countByLoanId(UUID loanId);

  /** JPQL cannot express ON CONFLICT; UNIQUE(loan_id) guards redelivery. @return 1 when this call created the row. */
  @Modifying
  @Query(nativeQuery = true, value = """
      INSERT INTO credit_assessment (id, loan_id, customer_id, score, band, ruleset_version, input_snapshot, assessed_at)
      VALUES (:id, :loanId, :customerId, :score, :band, :rulesetVersion, CAST(:snapshot AS jsonb), :assessedAt)
      ON CONFLICT (loan_id) DO NOTHING
      """)
  int insertIfAbsent(@Param("id") UUID id, @Param("loanId") UUID loanId, @Param("customerId") UUID customerId,
                     @Param("score") int score, @Param("band") String band,
                     @Param("rulesetVersion") int rulesetVersion, @Param("snapshot") String snapshot,
                     @Param("assessedAt") Instant assessedAt);

  @Query("""
      select new vn.abbank.lo.scoring.model.Assessment(a.loanId, a.customerId, a.score, a.band, a.rulesetVersion,
                                                        a.assessedAt, true)
      from CreditAssessment a where a.loanId = :loanId
      """)
  Optional<Assessment> findAssessment(@Param("loanId") UUID loanId);
}
