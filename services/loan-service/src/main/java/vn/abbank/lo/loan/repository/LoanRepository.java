package vn.abbank.lo.loan.repository;

import vn.abbank.lo.loan.model.Loan;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LoanRepository extends JpaRepository<Loan, UUID> {

  List<Loan> findByCustomerIdOrderByIdDesc(UUID customerId);

  /**
   * Conditional status update: only rows whose current status is in {@code from} move. The row is locked first,
   * so under concurrency the loser re-evaluates against the winner's committed state. Returns the previous status
   * of the moved row, or an empty list when the update lost (0 rows).
   */
  @Query(value = """
      UPDATE loan l SET status = :to, updated_at = now(),
             closed_at = CASE WHEN CAST(:to AS text) IN ('APPROVED','REJECTED','CANCELLED','FAILED') THEN now() ELSE l.closed_at END
        FROM (SELECT id, status FROM loan WHERE id = :id FOR UPDATE) o
       WHERE l.id = o.id AND o.status IN (:from)
      RETURNING o.status
      """, nativeQuery = true)
  List<String> transition(@Param("id") UUID id, @Param("to") String to, @Param("from") Collection<String> from);
}
