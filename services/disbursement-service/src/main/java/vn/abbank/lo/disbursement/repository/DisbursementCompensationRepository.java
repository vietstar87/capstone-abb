package vn.abbank.lo.disbursement.repository;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.abbank.lo.disbursement.model.DisbursementCompensation;

public interface DisbursementCompensationRepository extends JpaRepository<DisbursementCompensation, UUID> {

  /** @return 1 when this call wrote the compensation row, 0 when it already existed */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "INSERT INTO disbursement_compensation(loan_id, reason) VALUES (:loanId, :reason) "
      + "ON CONFLICT (loan_id) DO NOTHING", nativeQuery = true)
  int insertIfAbsent(@Param("loanId") UUID loanId, @Param("reason") String reason);
}
