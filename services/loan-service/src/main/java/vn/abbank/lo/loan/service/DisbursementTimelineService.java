package vn.abbank.lo.loan.service;

import org.springframework.stereotype.Service;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.loan.model.LoanTimelineNote;
import vn.abbank.lo.loan.repository.LoanRepository;
import vn.abbank.lo.loan.repository.TimelineNoteRepository;

/**
 * Disbursement* events become timeline notes only. The loan status is never touched: disbursement is a SIMULATED
 * downstream result shown on the timeline, not a loan state. Runs inside the consumer's transaction.
 */
@Service
public class DisbursementTimelineService {

  private final LoanRepository loans;
  private final TimelineNoteRepository notes;
  private final LoanTransitions transitions;

  public DisbursementTimelineService(LoanRepository loans, TimelineNoteRepository notes,
                                     LoanTransitions transitions) {
    this.loans = loans;
    this.notes = notes;
    this.transitions = transitions;
  }

  public void record(EventEnvelope e) {
    if (!loans.existsById(e.aggregateId())) {
      transitions.reject(e.aggregateId(), e.eventId(), e.eventType(), "LOAN_NOT_FOUND");
      return;
    }
    notes.save(new LoanTimelineNote(e.aggregateId(), e.eventType()));
    transitions.evictAfterCommit(e.aggregateId());
  }
}
