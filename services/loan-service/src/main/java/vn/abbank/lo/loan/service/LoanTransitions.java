package vn.abbank.lo.loan.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.abbank.lo.common.cache.CacheAsideSupport;
import vn.abbank.lo.loan.repository.LoanRepository;
import vn.abbank.lo.loan.model.LoanStatus;
import vn.abbank.lo.loan.model.TransitionRules;

/**
 * The only place a loan status changes: conditional update from the from-set in {@code loan_transition_rule},
 * history row, and cache eviction after commit. Callers must already be in a transaction.
 */
@Component
public class LoanTransitions {

  private static final Logger log = LoggerFactory.getLogger(LoanTransitions.class);
  public static final String CACHE_PREFIX = "loan:";

  private final LoanRepository loans;
  private final TransitionRules rules;
  private final JdbcClient jdbc;
  private final CacheAsideSupport cache;

  public LoanTransitions(LoanRepository loans, TransitionRules rules, JdbcClient jdbc, CacheAsideSupport cache) {
    this.loans = loans;
    this.rules = rules;
    this.jdbc = jdbc;
    this.cache = cache;
  }

  /** @return true when this call won the transition; false when 0 rows moved (lost / not applicable). */
  public boolean apply(UUID loanId, LoanStatus to, String cause, UUID eventId) {
    return move(loanId, to, cause, eventId).isPresent();
  }

  /** Like {@link #apply} but returns the previous status when this call won, empty when it lost. */
  public Optional<LoanStatus> move(UUID loanId, LoanStatus to, String cause, UUID eventId) {
    List<String> moved = loans.transition(loanId, to.name(), rules.fromSet(to));
    if (moved.isEmpty()) {
      return Optional.empty();
    }
    jdbc.sql("INSERT INTO loan_status_history(loan_id, from_status, to_status, cause, event_id) "
            + "VALUES (:l, :f, :t, :c, :e)")
        .param("l", loanId).param("f", moved.get(0)).param("t", to.name()).param("c", cause).param("e", eventId)
        .update();
    log.info("loan transition loanId={} from={} to={} cause={}", loanId, moved.get(0), to, cause);
    evictAfterCommit(loanId);
    return Optional.of(LoanStatus.valueOf(moved.get(0)));
  }

  /** Explicit record of the losing side of a rejected transition (BR-13). */
  public void reject(UUID loanId, UUID eventId, String eventType, LoanStatus wanted) {
    String current = jdbc.sql("SELECT status FROM loan WHERE id = :id").param("id", loanId)
        .query(String.class).optional().orElse(null);
    String reason = current == null
        ? "LOAN_NOT_FOUND"
        : "Hồ sơ đang ở trạng thái " + current + ", không thể chuyển sang " + wanted;
    reject(loanId, eventId, eventType, reason);
  }

  public Optional<LoanStatus> currentStatus(UUID loanId) {
    return jdbc.sql("SELECT status FROM loan WHERE id = :id").param("id", loanId)
        .query(String.class).optional().map(LoanStatus::valueOf);
  }

  /** Records a rejection with an explicit reason (logged at WARN, never silent). */
  public void reject(UUID loanId, UUID eventId, String eventType, String reason) {
    jdbc.sql("INSERT INTO loan_event_rejection(loan_id, event_id, event_type, reason) VALUES (:l, :e, :t, :r)")
        .param("l", loanId).param("e", eventId).param("t", eventType).param("r", reason).update();
    log.warn("event {} ({}) rejected for loan {}: {}", eventId, eventType, loanId, reason);
  }

  public void evictAfterCommit(UUID loanId) {
    String key = CACHE_PREFIX + loanId;
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override public void afterCommit() { cache.evict(key); }
      });
    } else {
      cache.evict(key);
    }
  }
}
