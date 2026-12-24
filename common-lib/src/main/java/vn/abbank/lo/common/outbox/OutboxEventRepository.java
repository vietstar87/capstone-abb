package vn.abbank.lo.common.outbox;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

  /** Transaction-scoped advisory lock: only one instance per service relays at a time. */
  @Query(value = "SELECT pg_try_advisory_xact_lock(hashtext(:name))", nativeQuery = true)
  boolean tryAdvisoryXactLock(@Param("name") String name);

  List<OutboxEvent> findTop100BySentAtIsNullOrderBySeqAsc();
}
