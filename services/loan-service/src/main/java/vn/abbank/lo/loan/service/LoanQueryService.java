package vn.abbank.lo.loan.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import vn.abbank.lo.common.cache.CacheAsideSupport;
import vn.abbank.lo.loan.dto.LoanView;
import vn.abbank.lo.loan.model.Loan;
import vn.abbank.lo.loan.repository.LoanRepository;
import vn.abbank.lo.loan.repository.LoanStatusHistoryRepository;
import vn.abbank.lo.loan.repository.TimelineNoteRepository;

/** Read side. Detail is cache-aside in Redis; the database stays the source of truth. */
@Service
public class LoanQueryService {

  private final LoanRepository loans;
  private final LoanStatusHistoryRepository historyRows;
  private final TimelineNoteRepository timelineNotes;
  private final CacheAsideSupport cache;

  public LoanQueryService(LoanRepository loans, LoanStatusHistoryRepository historyRows,
                          TimelineNoteRepository timelineNotes, CacheAsideSupport cache) {
    this.loans = loans;
    this.historyRows = historyRows;
    this.timelineNotes = timelineNotes;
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
    List<LoanView.HistoryEntry> history = historyRows.findByLoanIdOrderByIdAsc(l.getId()).stream()
        .map(h -> new LoanView.HistoryEntry(h.fromStatus(), h.toStatus(), h.occurredAt())).toList();
    List<LoanView.TimelineNote> timeline = timelineNotes.findByLoanIdOrderByIdAsc(l.getId()).stream()
        .map(n -> new LoanView.TimelineNote(n.kind(), n.occurredAt())).toList();
    return view(l, history, timeline);
  }

  private static LoanView view(Loan l, List<LoanView.HistoryEntry> history, List<LoanView.TimelineNote> timeline) {
    return new LoanView(l.getId(), l.customerId(), l.amount(), l.termMonths(), l.purpose(),
        l.declaredMonthlyIncome(), l.currency(), l.status().name(), l.createdAt(), l.updatedAt(), l.closedAt(),
        history, timeline);
  }
}
