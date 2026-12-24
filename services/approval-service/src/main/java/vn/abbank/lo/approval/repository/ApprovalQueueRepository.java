package vn.abbank.lo.approval.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import vn.abbank.lo.approval.model.ApprovalQueueEntry;
import vn.abbank.lo.approval.model.QueueEntry;

/** Approval queue rows. Status changes are always conditional UPDATEs (BR-04, BR-05). */
public interface ApprovalQueueRepository extends JpaRepository<ApprovalQueueEntry, UUID> {

  /** ON CONFLICT DO NOTHING is not expressible in JPQL. @return 1 when a new row was inserted, 0 when the loan was already queued. */
  @Transactional
  @Modifying
  @Query(nativeQuery = true, value = "INSERT INTO approval_queue_entry(loan_id, customer_id, amount, term_months, purpose, "
      + "declared_monthly_income, score, band, state, queued_at, trace_id) "
      + "VALUES (:loanId, :customerId, :amount, :termMonths, :purpose, :income, :score, :band, 'QUEUED', :queuedAt, :traceId) "
      + "ON CONFLICT (loan_id) DO NOTHING")
  int insertQueued(@Param("loanId") UUID loanId, @Param("customerId") UUID customerId, @Param("amount") long amount,
                   @Param("termMonths") int termMonths, @Param("purpose") String purpose,
                   @Param("income") long declaredMonthlyIncome, @Param("score") int score, @Param("band") String band,
                   @Param("queuedAt") Instant queuedAt, @Param("traceId") String traceId);

  /** ON CONFLICT DO NOTHING is not expressible in JPQL. @return 1 when this call created the ENQUEUE_FAILED row. */
  @Transactional
  @Modifying
  @Query(nativeQuery = true, value = "INSERT INTO approval_queue_entry(loan_id, customer_id, amount, term_months, purpose, "
      + "declared_monthly_income, score, band, state, queued_at) "
      + "VALUES (:loanId, :customerId, :amount, :termMonths, :purpose, :income, :score, :band, 'ENQUEUE_FAILED', now()) "
      + "ON CONFLICT (loan_id) DO NOTHING")
  int insertEnqueueFailed(@Param("loanId") UUID loanId, @Param("customerId") UUID customerId, @Param("amount") long amount,
                          @Param("termMonths") int termMonths, @Param("purpose") String purpose,
                          @Param("income") long declaredMonthlyIncome, @Param("score") int score, @Param("band") String band);

  @Query("select new vn.abbank.lo.approval.model.QueueEntry(e.loanId, e.customerId, e.amount, e.termMonths, e.purpose, "
      + "e.declaredMonthlyIncome, e.score, e.band, e.queuedAt) from ApprovalQueueEntry e "
      + "where e.state = 'QUEUED' order by e.queuedAt, e.loanId")
  List<QueueEntry> queued();

  @Query("select new vn.abbank.lo.approval.model.QueueEntry(e.loanId, e.customerId, e.amount, e.termMonths, e.purpose, "
      + "e.declaredMonthlyIncome, e.score, e.band, e.queuedAt) from ApprovalQueueEntry e where e.loanId = :id")
  Optional<QueueEntry> findEntry(@Param("id") UUID loanId);

  @Query("select e.traceId from ApprovalQueueEntry e where e.loanId = :id")
  Optional<String> traceId(@Param("id") UUID loanId);

  @Query("select e.state from ApprovalQueueEntry e where e.loanId = :id")
  Optional<String> state(@Param("id") UUID loanId);

  /** Conditional transition; 0 rows means somebody else won or the entry is not decidable. */
  @Transactional
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("update ApprovalQueueEntry e set e.state = :to where e.loanId = :id and e.state = :from")
  int transition(@Param("id") UUID loanId, @Param("from") String from, @Param("to") String to);
}
