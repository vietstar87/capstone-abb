package vn.abbank.lo.loan.service;

import org.springframework.stereotype.Service;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.loan.repository.TimelineNoteRepository;

/**
 * Disbursement* events become timeline notes only. The loan status is never touched: disbursement is a SIMULATED
 * downstream result shown on the timeline, not a loan state. Runs inside the consumer's transaction.
 */
@Service
public class DisbursementTimelineService {

  private final TimelineNoteRepository notes;
  private final LoanTransitions transitions;

  public DisbursementTimelineService(TimelineNoteRepository notes, LoanTransitions transitions) {
    this.notes = notes;
    this.transitions = transitions;
  }

  public void record(EventEnvelope e) {
    if (notes.insertForLoan(e.aggregateId(), e.eventType()) == 0) {
      transitions.reject(e.aggregateId(), e.eventId(), e.eventType(), "LOAN_NOT_FOUND");
      return;
    }
    transitions.evictAfterCommit(e.aggregateId());
  }
}
