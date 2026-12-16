package vn.abbank.lo.admin.repository;

import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.abbank.lo.admin.model.ReplayLog;

/** Append-only {@code replay_log}. */
public interface ReplayLogRepository extends JpaRepository<ReplayLog, Long> {

  List<ReplayLog> findAllByOrderByIdDesc(Pageable page);
}
