package vn.abbank.lo.notification.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.abbank.lo.notification.model.Notification;

/** Native statements: {@code ON CONFLICT DO NOTHING} and DB-side {@code now()} have no JPQL equivalent. */
public interface NotificationRepository extends JpaRepository<Notification, UUID> {

  List<Notification> findByCustomerIdOrderByCreatedAtDescIdAsc(UUID customerId);

  List<Notification> findByLoanIdOrderByCreatedAtAscIdAsc(UUID loanId);

  long countByCustomerIdAndReadAtIsNull(UUID customerId);

  Optional<Notification> findByIdAndCustomerId(UUID id, UUID customerId);

  /** @return 1 when stored, 0 when {@code (loan_id, type)} already has a notification */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "INSERT INTO notification(id, customer_id, loan_id, type, content) "
      + "VALUES (:id, :customerId, :loanId, :type, :content) ON CONFLICT (loan_id, type) DO NOTHING",
      nativeQuery = true)
  int insertIfAbsent(@Param("id") UUID id, @Param("customerId") UUID customerId, @Param("loanId") UUID loanId,
      @Param("type") String type, @Param("content") String content);

  /** Repeating keeps the first read time. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "UPDATE notification SET read_at = COALESCE(read_at, now()) WHERE id = :id AND customer_id = :customerId",
      nativeQuery = true)
  int markRead(@Param("id") UUID id, @Param("customerId") UUID customerId);
}
