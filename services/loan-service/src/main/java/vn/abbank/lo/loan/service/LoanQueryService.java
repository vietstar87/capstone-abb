package vn.abbank.lo.loan.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import vn.abbank.lo.common.cache.CacheAsideSupport;
import vn.abbank.lo.loan.dto.LoanView;
import vn.abbank.lo.loan.model.Loan;
import vn.abbank.lo.loan.repository.LoanRepository;

/** Read side. Detail is cache-aside in Redis; the database stays the source of truth. */
@Service
public class LoanQueryService {

  private final LoanRepository loans;
  private final JdbcClient jdbc;
  private final CacheAsideSupport cache;

  public LoanQueryService(LoanRepository loans, JdbcClient jdbc, CacheAsideSupport cache) {
    this.loans = loans;
    this.jdbc = jdbc;
    this.cache = cache;
  }

  public Optional<LoanView> detail(UUID id) {
    return Optional.ofNullable(cache.getOrLoad(LoanTransitions.CACHE_PREFIX + id, LoanView.class,
        () -> loans.findById(id).map(this::fullView).orElse(null)));
  }

  /** Uncached read used right after a write. */
  public LoanView load(UUID id) {
    return loans.findById(id).map(this::fullView).orElseThrow();
  }

  public List<LoanView> listFor(UUID customerId) {
    return loans.findByCustomerIdOrderByIdDesc(customerId).stream().map(l -> view(l, null, null)).toList();
  }

  private LoanView fullView(Loan l) {
    List<LoanView.HistoryEntry> history = jdbc.sql(
            "SELECT from_status, to_status, occurred_at FROM loan_status_history WHERE loan_id = :id ORDER BY id")
        .param("id", l.getId())
        .query((rs, i) -> new LoanView.HistoryEntry(rs.getString("from_status"), rs.getString("to_status"),
            rs.getTimestamp("occurred_at").toInstant()))
        .list();
    List<LoanView.TimelineNote> timeline = jdbc.sql(
            "SELECT kind, occurred_at FROM loan_timeline_note WHERE loan_id = :id ORDER BY id")
        .param("id", l.getId())
        .query((rs, i) -> new LoanView.TimelineNote(rs.getString("kind"), rs.getTimestamp("occurred_at").toInstant()))
        .list();
    return view(l, history, timeline);
  }

  private static LoanView view(Loan l, List<LoanView.HistoryEntry> history, List<LoanView.TimelineNote> timeline) {
    return new LoanView(l.getId(), l.customerId(), l.amount(), l.termMonths(), l.purpose(),
        l.declaredMonthlyIncome(), l.currency(), l.status().name(), l.createdAt(), l.updatedAt(), l.closedAt(),
        history, timeline);
  }
}
