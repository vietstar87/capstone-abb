package vn.abbank.lo.admin.repository;

import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.abbank.lo.admin.model.PermissionChangeLog;

/** Append-only (the database refuses UPDATE/DELETE; see changelog admin-005). */
public interface PermissionChangeLogRepository extends JpaRepository<PermissionChangeLog, Long> {

  List<PermissionChangeLog> findAllByOrderByIdDesc(Pageable page);

  /**
   * Blocks until this transaction holds the per-subject advisory lock (released at commit/rollback). Must run
   * inside a transaction; the lock has no JPQL form.
   */
  @Query(value = "SELECT CAST(pg_advisory_xact_lock(hashtext(:subject)) AS text)", nativeQuery = true)
  String lockSubject(@Param("subject") String subject);
}
