package vn.abbank.lo.disbursement.repository;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.abbank.lo.disbursement.model.Disbursement;

/** Native statements: {@code ON CONFLICT DO NOTHING} and DB-side {@code now()} have no JPQL equivalent. */
public interface DisbursementRepository extends JpaRepository<Disbursement, UUID> {

  Optional<Disbursement> findByLoanId(UUID loanId);

  /** @return 1 when this call created the PROCESSING row, 0 when the loan already has one */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "INSERT INTO disbursement(id, loan_id, customer_id, amount, status) "
      + "VALUES (:id, :loanId, :customerId, :amount, 'PROCESSING') ON CONFLICT (loan_id) DO NOTHING",
      nativeQuery = true)
  int startIfAbsent(@Param("id") UUID id, @Param("loanId") UUID loanId, @Param("customerId") UUID customerId,
      @Param("amount") long amount);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "UPDATE disbursement SET status = 'SUCCEEDED', updated_at = now() WHERE loan_id = :loanId",
      nativeQuery = true)
  int markSucceeded(@Param("loanId") UUID loanId);

  /** Only the call that wins {@code PROCESSING -> FAILED} gets 1. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "UPDATE disbursement SET status = 'FAILED', failure_reason = :reason, updated_at = now() "
      + "WHERE loan_id = :loanId AND status = 'PROCESSING'", nativeQuery = true)
  int markFailedIfProcessing(@Param("loanId") UUID loanId, @Param("reason") String reason);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "UPDATE disbursement SET status = 'COMPENSATED', updated_at = now() WHERE loan_id = :loanId",
      nativeQuery = true)
  int markCompensated(@Param("loanId") UUID loanId);
}
