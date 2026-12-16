package vn.abbank.lo.admin.repository;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.abbank.lo.admin.model.LoanOverview;

public interface LoanOverviewRepository extends JpaRepository<LoanOverview, UUID> {

  /** Creates the row on first sight of a loan (ON CONFLICT has no JPQL form). Must run inside a transaction. */
  @Modifying
  @Query(value = "INSERT INTO loan_overview(loan_id, status, last_event_id) VALUES (:id, 'PENDING', :event) "
      + "ON CONFLICT (loan_id) DO NOTHING", nativeQuery = true)
  int insertIfAbsent(@Param("id") UUID id, @Param("event") String event);

  /** Row lock: serialises the events of one loan across topics. Must run inside the consumer transaction. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select l from LoanOverview l where l.loanId = :id")
  Optional<LoanOverview> lockById(@Param("id") UUID id);

  @Query("select l.status from LoanOverview l where l.loanId = :id")
  Optional<String> findStatus(@Param("id") UUID id);

  List<LoanOverview> findAllByOrderByUpdatedAtDescLoanIdAsc(Pageable page);

  List<LoanOverview> findByStatusOrderByUpdatedAtDescLoanIdAsc(String status, Pageable page);
}
